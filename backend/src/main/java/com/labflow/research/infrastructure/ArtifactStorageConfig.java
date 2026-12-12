package com.labflow.research.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.file.Path;

@Configuration
class ArtifactStorageConfig {
    @Bean
    ArtifactStorage artifactStorage(Environment environment,
            @Value("${labflow.artifact-storage.endpoint:}") String endpoint,
            @Value("${labflow.artifact-storage.access-key:}") String accessKey,
            @Value("${labflow.artifact-storage.secret-key:}") String secretKey,
            @Value("${labflow.artifact-storage.bucket:labflow-artifacts}") String bucket) {
        // Never switch a partially configured or unavailable MinIO installation to disk.
        if (environment.matchesProfiles("dev & !prod")
                && endpoint.isBlank() && accessKey.isBlank() && secretKey.isBlank()) {
            return new LocalArtifactStorage(Path.of("data", "attachments"));
        }
        return new MinioArtifactStorage(endpoint, accessKey, secretKey, bucket);
    }
}
