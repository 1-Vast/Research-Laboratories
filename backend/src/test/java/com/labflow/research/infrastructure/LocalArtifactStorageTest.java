package com.labflow.research.infrastructure;

import com.labflow.shared.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalArtifactStorageTest {
    @Test
    void onlyUnconfiguredDevelopmentUsesLocalFiles() {
        ArtifactStorageConfig config = new ArtifactStorageConfig();
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");
        assertThat(config.artifactStorage(env, "", "", "", "bucket")).isInstanceOf(LocalArtifactStorage.class);
        assertThatThrownBy(() -> config.artifactStorage(env, "http://localhost:9000", "", "", "bucket")
                .requireConfigured()).isInstanceOf(BusinessException.class);
        env.setActiveProfiles("dev", "prod");
        assertThatThrownBy(() -> config.artifactStorage(env, "", "", "", "bucket")
                .requireConfigured()).isInstanceOf(BusinessException.class);
    }

    @Test
    void persistentFilesAreIsolatedByTypeAndRemovalIsRepeatable(@TempDir Path root) throws IOException {
        ArtifactStorage storage = new LocalArtifactStorage(root);
        UUID id = UUID.randomUUID();
        String key = "tasks/" + id;
        byte[] data = {1, 2, 3};
        storage.put(key, new ByteArrayInputStream(data), data.length, "image/png");
        storage.remove("artifacts/" + id);
        try (var input = new LocalArtifactStorage(root).open(key)) {
            assertThat(input.readAllBytes()).isEqualTo(data);
        }
        storage.remove(key);
        storage.remove(key);
        assertThat(root).isEmptyDirectory();
        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsPathsOutsideTheGeneratedKeyFormat(@TempDir Path root) {
        ArtifactStorage storage = new LocalArtifactStorage(root);
        assertThatThrownBy(() -> storage.remove("tasks/../../labflow.mv.db"))
                .isInstanceOf(BusinessException.class).hasMessage("附件标识无效");
    }
}
