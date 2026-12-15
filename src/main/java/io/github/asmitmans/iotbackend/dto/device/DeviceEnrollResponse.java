package io.github.asmitmans.iotbackend.dto.device;

import io.github.asmitmans.iotbackend.entity.DeviceStatus;

import java.util.UUID;

public class DeviceEnrollResponse {

    private UUID publicId;

    private String serialNumber;

    private String name;

    private DeviceStatus status;

    public DeviceEnrollResponse() {
    }

    public DeviceEnrollResponse(UUID publicId, String serialNumber, String name, DeviceStatus status) {
        this.publicId = publicId;
        this.serialNumber = serialNumber;
        this.name = name;
        this.status = status;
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

}