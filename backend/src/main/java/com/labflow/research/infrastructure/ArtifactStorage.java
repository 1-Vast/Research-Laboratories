package com.labflow.research.infrastructure;

import java.io.InputStream;

public interface ArtifactStorage {
    void requireConfigured();
    void put(String key, InputStream content, long size, String type);
    InputStream open(String key);
    void remove(String key);
}
