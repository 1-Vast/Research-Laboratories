package com.labflow.research.domain;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;

import java.time.Instant;
import java.util.Locale;

public record ArtifactAttachment(long id, long artifactId, long uploaderId, String objectKey, String fileName,
                                 String contentType, long sizeBytes, boolean ready, Instant createdAt,
                                 Instant uploadedAt) {
    public static final long MAX_SIZE = 20 * 1024 * 1024;

    public static String allowedType(String fileName) {
        if (fileName.isBlank() || fileName.endsWith(".") || !fileName.equals(fileName.strip())
                || fileName.codePoints().anyMatch(c -> Character.isISOControl(c)
                        || Character.getType(c) == Character.FORMAT || "/\\:\"<>|?*".indexOf(c) >= 0)) {
            throw invalid("附件文件名不合法");
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        throw invalid("附件仅支持 PDF、PNG 和 JPEG");
    }

    public void validateContent(long size, byte[] header) {
        validateContent(contentType, sizeBytes, size, header);
    }

    public static void validateContent(String type, long expectedSize, long size, byte[] header) {
        boolean matches = switch (type) {
            case "application/pdf" -> startsWith(header, '%', 'P', 'D', 'F', '-');
            case "image/png" -> startsWith(header, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);
            case "image/jpeg" -> startsWith(header, 0xff, 0xd8, 0xff);
            default -> false;
        };
        if (size != expectedSize || size < 1 || size > MAX_SIZE || !matches) {
            throw invalid("附件大小或文件内容与登记信息不符");
        }
    }

    private static boolean startsWith(byte[] header, int... signature) {
        if (header.length < signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(header[i]) != signature[i]) return false;
        }
        return true;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
