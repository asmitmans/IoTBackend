package io.github.asmitmans.iotbackend.dto.device;

import io.github.asmitmans.iotbackend.entity.DeviceStatus;

public class DeviceClaimResponse {

    private String serialNumber;

    private DeviceStatus status;

    private String apiKeyPlain;

    public DeviceClaimResponse() {
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public DeviceStatus getStatus() {
        return status;
    }

    public void setStatus(DeviceStatus status) {
        this.status = status;
    }

    public String getApiKeyPlain() {
        return apiKeyPlain;
    }

    public void setApiKeyPlain(String apiKeyPlain) {
        this.apiKeyPlain = apiKeyPlain;
    }

}
