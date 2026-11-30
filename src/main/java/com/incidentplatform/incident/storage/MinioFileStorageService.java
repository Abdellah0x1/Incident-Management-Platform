package com.incidentplatform.incident.storage;

import com.incidentplatform.common.Exception.ApiException;
import com.incidentplatform.common.config.MinioProperties;
import io.minio.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class MinioFileStorageService implements FileStorageService {

    private final MinioClient minioClient;
    private final MinioProperties minioProperties;

    @Override
    public String store(MultipartFile file, Long incidentId) {
        if (file == null || file.isEmpty()) {
            throw new ApiException("File must not be empty");
        }

        String bucket = minioProperties.getBucket();
        ensureBucketExists(bucket);

        String sanitizedName = sanitizeFilename(file.getOriginalFilename());
        String objectKey = String.format("incidents/%d/%s_%s", incidentId, UUID.randomUUID(), sanitizedName);

        try (InputStream inputStream = file.getInputStream()) {
            String contentType = file.getContentType() != null
                    ? file.getContentType()
                    : "application/octet-stream";

            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(inputStream, file.getSize(), -1)
                            .contentType(contentType)
                            .build()
            );
            return objectKey;
        } catch (Exception ex) {
            log.error("Failed to upload file '{}' to MinIO: {}", objectKey, ex.getMessage());
            throw new ApiException("Failed to store file: " + ex.getMessage());
        }
    }

    @Override
    public InputStream load(String objectKey) {
        try {
            return minioClient.getObject(
                    GetObjectArgs.builder()
                            .bucket(minioProperties.getBucket())
                            .object(objectKey)
                            .build()
            );
        } catch (Exception ex) {
            log.error("Failed to load file '{}' from MinIO: {}", objectKey, ex.getMessage());
            throw new ApiException("Failed to load file: " + ex.getMessage());
        }
    }

    @Override
    public void delete(String objectKey) {
        try {
            minioClient.removeObject(
                    RemoveObjectArgs.builder()
                            .bucket(minioProperties.getBucket())
                            .object(objectKey)
                            .build()
            );
        } catch (Exception ex) {
            log.error("Failed to delete file '{}' from MinIO: {}", objectKey, ex.getMessage());
            throw new ApiException("Failed to delete file: " + ex.getMessage());
        }
    }

    private void ensureBucketExists(String bucket) {
        try {
            boolean exists = minioClient.bucketExists(
                    BucketExistsArgs.builder().bucket(bucket).build()
            );
            if (!exists) {
                minioClient.makeBucket(
                        MakeBucketArgs.builder().bucket(bucket).build()
                );
                log.info("Created MinIO bucket '{}'", bucket);
            }
        } catch (Exception ex) {
            throw new ApiException("Failed to verify or create MinIO bucket: " + ex.getMessage());
        }
    }

    private String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "file";
        }
        String baseName = originalFilename.replace('\\', '/');
        int lastSlash = baseName.lastIndexOf('/');
        if (lastSlash >= 0) {
            baseName = baseName.substring(lastSlash + 1);
        }
        return baseName.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
