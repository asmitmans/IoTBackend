package io.github.asmitmans.iotbackend.dto.device;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class DeviceCommandRequest {

    @NotBlank
    @Size(max = 50)
    private String type;

    private String payload;

    public DeviceCommandRequest() {
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

}
