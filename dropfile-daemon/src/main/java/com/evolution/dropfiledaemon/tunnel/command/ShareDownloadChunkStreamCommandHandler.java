package com.evolution.dropfiledaemon.tunnel.command;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.share.ShareFile;
import com.evolution.dropfile.store.share.ShareFileStore;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.ApiShareFileHelper;
import com.evolution.dropfiledaemon.tunnel.command.dto.ShareDownloadChunkStreamTunnelRequest;
import com.evolution.dropfiledaemon.tunnel.framework.server.command.CommandHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;

@RequiredArgsConstructor
@Component
public class ShareDownloadChunkStreamCommandHandler
        implements CommandHandler<ShareDownloadChunkStreamTunnelRequest, InputStream> {

    public static final String COMMAND_NAME = "share-download-chunk-stream";

    private final FileHelper fileHelper;

    private final ShareFileStore shareFileStore;

    private final ApiShareFileHelper apiShareFileHelper;

    private final DaemonApplicationProperties daemonApplicationProperties;

    @Override
    public String getCommandName() {
        return COMMAND_NAME;
    }

    @Override
    public Class<ShareDownloadChunkStreamTunnelRequest> getPayloadType() {
        return ShareDownloadChunkStreamTunnelRequest.class;
    }

    @Override
    public InputStream handle(ShareDownloadChunkStreamTunnelRequest request) throws Exception {
        ShareFile shareFile = shareFileStore
                .getRequired(request.id())
                .getValue();

        if (!apiShareFileHelper.isAccessible(shareFile)) {
            throw new IllegalStateException("The shared file is not accessible");
        }

        Path path = Paths.get(shareFile.resourceRealPath());
        long fileSize = shareFile.size();
        long skip = request.position();
        int take = request.size();

        int maxLimit = daemonApplicationProperties.daemonTunnelServerChunkLimitMax;

        if (take > maxLimit) {
            throw new IllegalArgumentException(
                    "Requested chunk size %d exceeds maximum limit %d".formatted(take, maxLimit)
            );
        }

        long remainingBytes = fileSize - skip;
        int expectedMin = (int) Math.min(daemonApplicationProperties.daemonTunnelServerChunkLimitMin, remainingBytes);

        if (take < expectedMin) {
            throw new IllegalArgumentException(
                    "Requested chunk size %d is below minimum limit %d (remaining bytes: %d)"
                            .formatted(take, expectedMin, remainingBytes)
            );
        }

        return fileHelper.readStream(path, skip, take);
    }
}
