package io.github.asmitmans.iotbackend.service;

import io.github.asmitmans.iotbackend.dto.device.DevicePending;
import io.github.asmitmans.iotbackend.exception.ResourceNotFoundException;
import io.github.asmitmans.iotbackend.repository.DeviceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DevicePendingService {

    private final DeviceRepository deviceRepository;

    public DevicePendingService(DeviceRepository deviceRepository) {
        this.deviceRepository = deviceRepository;
    }

    @Transactional(readOnly = true)
    public DevicePending get(Long deviceId) {
        return deviceRepository.findPendingById(deviceId)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
    }

}