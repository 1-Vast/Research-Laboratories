package com.labflow.research.infrastructure;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;

/** Development only. The browser never supplies the storage path or accesses it directly. */
final class LocalArtifactStorage implements ArtifactStorage {
    private static final Pattern KEY = Pattern.compile(
            "(artifacts|tasks)/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");
    private final Path directory;

    LocalArtifactStorage(Path directory) {
        this.directory = directory;
    }

    private Path file(String key) {
        if (!KEY.matcher(key).matches()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "附件标识无效");
        }
        return directory.resolve(key.replace('/', '-'));
    }

    @Override
    public void requireConfigured() {
        try {
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法创建本地附件目录");
        }
    }

    @Override
    public void put(String key, InputStream content, long size, String type) {
        Path target = file(key);
        requireConfigured();
        try {
            // Only pending uploads reach here. A retry can replace an interrupted write.
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法保存本地附件");
        }
    }

    @Override
    public InputStream open(String key) {
        try {
            return Files.newInputStream(file(key), LinkOption.NOFOLLOW_LINKS);
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法读取本地附件");
        }
    }

    @Override
    public void remove(String key) {
        try {
            Files.deleteIfExists(file(key));
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法删除本地附件");
        }
    }
}
