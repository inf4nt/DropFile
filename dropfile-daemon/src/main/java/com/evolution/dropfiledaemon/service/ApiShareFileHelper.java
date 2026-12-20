package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.store.share.ShareFile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;

@Component
public class ApiShareFileHelper {

    public boolean isAccessible(ShareFile shareFile) {
        if (!shareFile.accessible()) {
            return false;
        }

        try {
            // NOFOLLOW_LINKS: for a link this returns the attributes of the link itself,
            // so isRegularFile() is false and the size and mtime of its target are never compared.
            BasicFileAttributes attributes = Files.readAttributes(
                    Paths.get(shareFile.resourceRealPath()),
                    BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS
            );

            return attributes.isRegularFile()
                    && attributes.size() == shareFile.size()
                    && attributes.lastModifiedTime().toInstant().equals(shareFile.fileLastModified());
        } catch (IOException e) {
            return false;
        }
    }
}
