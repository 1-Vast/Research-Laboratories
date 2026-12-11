package com.labflow.research.interfaces.rest;

import com.labflow.shared.api.ApiResponse;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.web.TraceContext;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@Order(-1)
@RestControllerAdvice
public class ArtifactMultipartErrorHandler {
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> tooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ApiResponse.failure(ErrorCode.VALIDATION_FAILED.name(), "单个附件不得超过 20 MB",
                        null, TraceContext.currentTraceId()));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> missing() {
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.VALIDATION_FAILED.name(), "请选择要上传的文件",
                        null, TraceContext.currentTraceId()));
    }
}
