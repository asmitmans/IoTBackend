package io.github.asmitmans.iotbackend.repository;

import io.github.asmitmans.iotbackend.entity.DeviceCommand;
import io.github.asmitmans.iotbackend.entity.DeviceCommandStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public interface DeviceCommandRepository extends JpaRepository<DeviceCommand, Long> {

    Optional<DeviceCommand> findFirstByDeviceIdAndStatusOrderByQueuedAtAsc(Long deviceId, DeviceCommandStatus status);

    boolean existsByDeviceIdAndStatus(Long deviceId, DeviceCommandStatus status);

    List<DeviceCommand> findByDeviceIdAndStatusAndType(Long deviceId, DeviceCommandStatus status, String type);

}