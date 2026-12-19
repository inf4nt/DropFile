package com.evolution.dropfiledaemon.tunnel.command.dto;

import com.evolution.dropfile.common.CommonUtils;

import java.time.Instant;
import java.util.regex.Pattern;

public record ShareLsTunnelResponse(String id,
                                    String alias,
                                    String hash,
                                    long size,
                                    Instant created) {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

    public ShareLsTunnelResponse {
        if (!CommonUtils.isId(id)) {
            throw new IllegalArgumentException("The share list response has an id with a wrong shape");
        }
        if (hash == null || !SHA256_HEX.matcher(hash).matches()) {
            throw new IllegalArgumentException("The share list response has a hash with a wrong shape");
        }
        if (size < 0) {
            throw new IllegalArgumentException("The share list response has a negative size");
        }
        if (created == null) {
            throw new IllegalArgumentException("The share list response has no creation time");
        }
    }
}
