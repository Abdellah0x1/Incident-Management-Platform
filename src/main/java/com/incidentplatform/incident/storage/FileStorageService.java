package com.incidentplatform.incident.storage;

import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;

public interface FileStorageService {

    String store(MultipartFile file, Long incidentId);

    InputStream load(String objectKey);

    void delete(String objectKey);
}
