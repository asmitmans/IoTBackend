package io.github.asmitmans.iotbackend.dto.device;

import io.github.asmitmans.iotbackend.entity.DeviceStatus;

import java.util.UUID;

public class DeviceRegistrationResponse {

    private UUID publicId;

    private String serialNumber;

    private String name;

    private DeviceStatus status;

    private String apiKeyPrefix;

    private String apiKeyPlain;

    public DeviceRegistrationResponse() {
    }

    public UUID getPublicId() {
        return publicId;
    }

    public void setPublicId(UUID publicId) {
        this.publicId = publicId;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public DeviceStatus getStatus() {
        return status;
    }

    public void setStatus(DeviceStatus status) {
        this.status = status;
    }

    public String getApiKeyPrefix() {
        return apiKeyPrefix;
    }

    public void setApiKeyPrefix(String apiKeyPrefix) {
        this.apiKeyPrefix = apiKeyPrefix;
    }

    public String getApiKeyPlain() {
        return apiKeyPlain;
    }

    public void setApiKeyPlain(String apiKeyPlain) {
        this.apiKeyPlain = apiKeyPlain;
    }

}