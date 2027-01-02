package com.evolution.dropfiledaemon.facade;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.common.dto.ApiConnectionsShareAddRequestDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsShareLsResponseDTO;
import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.KeyValueStore;
import com.evolution.dropfile.store.share.ShareFile;
import com.evolution.dropfile.store.share.ShareFileStore;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.ApiShareFileHelper;
import com.evolution.dropfiledaemon.service.SafePathResolverHelper;
import com.evolution.dropfile.common.concurrent.RetryExecutor;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

@Slf4j
@RequiredArgsConstructor
@Component
public class ApiConnectionsShareFacade {

    private final DaemonApplicationProperties applicationProperties;

    private final FileHelper fileHelper;

    private final ShareFileStore shareFileStore;

    private final SafePathResolverHelper safePathResolverHelper;

    private final ApiShareFileHelper apiShareFileHelper;

    public ApiConnectionsShareLsResponseDTO add(ApiConnectionsShareAddRequestDTO requestDTO, @Nullable Long timeout) throws IOException, NoSuchAlgorithmException {
        Path source = Paths.get(requestDTO.resourcePath()).toAbsolutePath().normalize();

        Path realPath = safePathResolverHelper.safeExistingRealPathRegularFileResolver(source);

        safePathResolverHelper.validateSensitiveDaemonPath(realPath);

        String rawFileName = StringUtils.hasText(requestDTO.alias())
                ? Paths.get(requestDTO.alias()).getFileName().toString()
                : realPath.getFileName().toString();

        String alias = safePathResolverHelper.sanitizeFilename(rawFileName);

        String key = CommonUtils.generateId();
        ShareFile shareFile = shareFileStore.save(key,
                () -> {
                    Instant fileLastModified = Files.getLastModifiedTime(realPath).toInstant();
                    return new ShareFile(
                            alias,
                            source.toString(),
                            realPath.toString(),
                            null,
                            Files.size(realPath),
                            false,
                            fileLastModified,
                            Instant.now()
                    );
                },
                value -> {
                    Duration timeoutDuration = getTimeout(timeout);
                    log.info("Calculating sha256 file {} alias {} timeout {}", realPath, alias, timeoutDuration.toMillis());
                    String sha256 = calculateSha256(realPath, timeoutDuration);
                    log.info("Calculating sha256 file {} alias {} finished {}", realPath, alias, sha256);
                    return value.withHash(sha256).withAccessible(true);
                }
        );

        return map(key, shareFile);
    }

    private String calculateSha256(Path source, Duration timeout) {
        try {
            return RetryExecutor
                    .call(() -> fileHelper.sha256(source))
                    .attempts(1)
                    .callTimeout(timeout)
                    .run();
        } catch (ExecutionException e) {
            throw ThrowableUtils.rethrowRuntimeException(e);
        }
    }

    public List<ApiConnectionsShareLsResponseDTO> ls() {
        return shareFileStore.getAll()
                .entrySet()
                .stream()
                .map(it -> map(it.getKey(), it.getValue()))
                .toList();
    }

    public ApiBatchOperationResult rm(Set<CriteriaEnvelope> shareFileIdCriteriaEnvelopes) {
        KeyValueStore.RemoveResult removeResult = shareFileStore.removeByCriteria(shareFileIdCriteriaEnvelopes);
        return ApiBatchOperationResult.of(
                removeResult.removed(),
                removeResult.notFound(),
                removeResult.ambiguous()
        );
    }

    public void rmAll() {
        shareFileStore.removeAll();
    }

    private ApiConnectionsShareLsResponseDTO map(String id, ShareFile shareFile) {
        boolean accessible = apiShareFileHelper.isAccessible(shareFile);

        return new ApiConnectionsShareLsResponseDTO(
                id,
                shareFile.alias(),
                shareFile.resourcePath(),
                shareFile.resourceRealPath(),
                shareFile.hash(),
                CommonUtils.toDisplaySize(shareFile.size()),
                accessible,
                shareFile.created()
        );
    }

    public Duration getTimeout(@Nullable Long timeout) {
        return timeout != null && timeout > 0 ? Duration.ofMillis(timeout) : applicationProperties.daemonShareAddHashExecutionTimeout;
    }
}
