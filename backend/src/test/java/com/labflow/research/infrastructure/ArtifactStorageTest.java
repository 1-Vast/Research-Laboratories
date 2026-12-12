package com.labflow.research.infrastructure;

import com.labflow.shared.error.BusinessException;
import io.minio.BucketExistsArgs;
import io.minio.GetBucketPolicyArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ArtifactStorageTest {
    @Test
    void lazilyCreatesBucketOnceWithoutSettingAnAnonymousPolicy() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioArtifactStorage storage = new MinioArtifactStorage(client, "private-artifacts");
        verifyNoInteractions(client);
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
        when(client.getBucketPolicy(any(GetBucketPolicyArgs.class))).thenReturn("");

        CompletableFuture.allOf(CompletableFuture.runAsync(storage::prepare),
                CompletableFuture.runAsync(storage::prepare)).join();

        verify(client).bucketExists(any(BucketExistsArgs.class));
        verify(client).makeBucket(any(MakeBucketArgs.class));
        verify(client, times(2)).getBucketPolicy(any(GetBucketPolicyArgs.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void connectionFailureDoesNotPreventLaterRetry() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioArtifactStorage storage = new MinioArtifactStorage(client, "private-artifacts");
        when(client.bucketExists(any(BucketExistsArgs.class))).thenThrow(new IOException("offline")).thenReturn(true);
        when(client.getBucketPolicy(any(GetBucketPolicyArgs.class))).thenReturn("");

        assertThatThrownBy(storage::prepare).isInstanceOf(BusinessException.class)
                .hasMessage("成果附件存储暂时不可用");
        storage.prepare();

        verify(client, times(2)).bucketExists(any(BucketExistsArgs.class));
        verify(client).getBucketPolicy(any(GetBucketPolicyArgs.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void unconfiguredStorageProducesARequestTimeBusinessError() {
        MinioArtifactStorage storage = new MinioArtifactStorage("", "", "", "private-artifacts");
        assertThatThrownBy(storage::prepare).isInstanceOf(BusinessException.class)
                .hasMessage("成果附件存储尚未配置");
    }

    @ParameterizedTest
    @ValueSource(strings = {"""
            {"Statement":[{"Effect":"Allow","Principal":{"AWS":["*"]},"Action":"s3:GetObject",
              "Resource":"arn:aws:s3:::private-artifacts/*"}]}
            """, """
            {"Statement":[{"Effect":"Deny","Principal":"*","Action":"s3:GetObject",
              "Resource":"arn:aws:s3:::private-artifacts/*"}]}
            """})
    void rejectsExistingPolicyWithoutChangingIt(String policy) throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioArtifactStorage storage = new MinioArtifactStorage(client, "private-artifacts");
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        when(client.getBucketPolicy(any(GetBucketPolicyArgs.class))).thenReturn(policy);

        assertThatThrownBy(storage::prepare).isInstanceOf(BusinessException.class)
                .hasMessage("成果附件需要未配置桶策略的私有 MinIO 桶");
        verify(client).bucketExists(any(BucketExistsArgs.class));
        verify(client).getBucketPolicy(any(GetBucketPolicyArgs.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void rechecksPolicyBeforeDownloadsWhenPolicyChanges() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioArtifactStorage storage = new MinioArtifactStorage(client, "private-artifacts");
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        when(client.getBucketPolicy(any(GetBucketPolicyArgs.class))).thenReturn("", """
                {"Statement":[{"Effect":"Allow","Principal":"*","Action":"s3:GetObject",
                  "Resource":"arn:aws:s3:::private-artifacts/*"}]}
                """);

        storage.prepare();
        assertThatThrownBy(() -> storage.open("artifacts/example")).isInstanceOf(BusinessException.class)
                .hasMessage("成果附件需要未配置桶策略的私有 MinIO 桶");
        verify(client, never()).getObject(any(GetObjectArgs.class));
    }

    @Test
    void deniesUseWhenBucketPolicyReadIsForbidden() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioArtifactStorage storage = new MinioArtifactStorage(client, "private-artifacts");
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        ErrorResponseException denied = mock(ErrorResponseException.class);
        ErrorResponse error = mock(ErrorResponse.class);
        when(denied.errorResponse()).thenReturn(error);
        when(error.code()).thenReturn("AccessDenied");
        when(client.getBucketPolicy(any(GetBucketPolicyArgs.class))).thenThrow(denied);

        assertThatThrownBy(storage::prepare).isInstanceOf(BusinessException.class)
                .hasMessage("成果附件存储暂时不可用");
        verify(client).bucketExists(any(BucketExistsArgs.class));
        verify(client).getBucketPolicy(any(GetBucketPolicyArgs.class));
        verifyNoMoreInteractions(client);
    }
}
