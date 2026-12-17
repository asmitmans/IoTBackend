package io.github.asmitmans.iotbackend.service;

import io.github.asmitmans.iotbackend.dto.device.DevicePending;
import io.github.asmitmans.iotbackend.entity.DeviceCommandStatus;
import io.github.asmitmans.iotbackend.entity.DeviceConfigStatus;
import io.github.asmitmans.iotbackend.repository.DeviceCommandRepository;
import io.github.asmitmans.iotbackend.repository.DeviceConfigRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DevicePendingService {

    private final DeviceConfigRepository deviceConfigRepository;

    private final DeviceCommandRepository deviceCommandRepository;

    public DevicePendingService(DeviceConfigRepository deviceConfigRepository,
            DeviceCommandRepository deviceCommandRepository) {
        this.deviceConfigRepository = deviceConfigRepository;
        this.deviceCommandRepository = deviceCommandRepository;
    }

    @Transactional(readOnly = true)
    public DevicePending get(Long deviceId) {
        boolean configPending = deviceConfigRepository.existsByDeviceIdAndStatus(deviceId, DeviceConfigStatus.PENDING);
        boolean commandPending = deviceCommandRepository.existsByDeviceIdAndStatus(deviceId,
                DeviceCommandStatus.QUEUED);
        return new DevicePending(configPending, commandPending);
    }

}