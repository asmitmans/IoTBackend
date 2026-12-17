package io.github.asmitmans.iotbackend.dto.device;

public record DevicePending(boolean configPending, boolean commandPending) {
}