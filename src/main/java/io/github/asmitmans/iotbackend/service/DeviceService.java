package io.github.asmitmans.iotbackend.service;

import io.github.asmitmans.iotbackend.dto.device.*;
import io.github.asmitmans.iotbackend.entity.*;
import io.github.asmitmans.iotbackend.exception.ConflictException;
import io.github.asmitmans.iotbackend.exception.ResourceNotFoundException;
import io.github.asmitmans.iotbackend.repository.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;

    private final AccountRepository accountRepository;

    private final DeviceModelRepository deviceModelRepository;

    private final ApiKeyService apiKeyService;

    private final DevicePendingService devicePendingService;

    private final Clock clock;

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static final Set<DeviceStatus> ADMIN_SETTABLE_STATUSES = Set.of(DeviceStatus.ACTIVE, DeviceStatus.INACTIVE);

    public DeviceService(DeviceRepository deviceRepository, AccountRepository accountRepository,
            DeviceModelRepository deviceModelRepository, ApiKeyService apiKeyService,
            DevicePendingService devicePendingService, Clock clock) {
        this.deviceRepository = deviceRepository;
        this.accountRepository = accountRepository;
        this.deviceModelRepository = deviceModelRepository;
        this.apiKeyService = apiKeyService;
        this.devicePendingService = devicePendingService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Long resolveDeviceId(UUID publicId) {
        return deviceRepository.findByPublicId(publicId)
            .map(Device::getId)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
    }

    public DeviceRegistrationResponse register(DeviceRegistrationRequest request) {

        String serialNumber;
        do {
            serialNumber = generateSerial();
        }
        while (deviceRepository.findBySerialNumber(serialNumber).isPresent());

        DeviceModel model = deviceModelRepository.findById(request.getDeviceModelId())
            .orElseThrow(() -> new ResourceNotFoundException("Device model not found"));

        Device device = new Device();
        device.setSerialNumber(serialNumber);
        device.setDeviceModel(model);
        device.setStatus(DeviceStatus.UNCLAIMED);

        device = deviceRepository.save(device);

        DeviceRegistrationResponse response = new DeviceRegistrationResponse();
        response.setPublicId(device.getPublicId());
        response.setSerialNumber(device.getSerialNumber());
        response.setName(device.getName());
        response.setStatus(device.getStatus());

        return response;
    }

    @Transactional
    public DeviceEnrollResponse enroll(String serialNumber, UUID accountPublicId, String name) {
        Device device = deviceRepository.findBySerialNumberForUpdate(serialNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));

        if (device.getStatus() != DeviceStatus.UNCLAIMED) {
            throw new ConflictException("Device is not available for enrollment");
        }

        Account account = accountRepository.findByPublicId(accountPublicId)
            .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        device.setAccount(account);
        device.setName(name);
        device.setStatus(DeviceStatus.PENDING);
        device.setClaimExpiresAt(Instant.now(clock).plusSeconds(300));

        deviceRepository.save(device);

        return new DeviceEnrollResponse(device.getPublicId(), device.getSerialNumber(), device.getName(),
                device.getStatus());
    }

    @Transactional
    public DeviceClaimResponse claim(String serialNumber) {
        Device device = deviceRepository.findBySerialNumber(serialNumber)
            .orElseThrow(() -> new ResourceNotFoundException("Device not " + "found"));

        if (device.getStatus() != DeviceStatus.PENDING) {
            throw new ConflictException("Device is not pending enrollment");
        }

        Instant now = Instant.now(clock);

        if (now.isAfter(device.getClaimExpiresAt())) {
            device.setStatus(DeviceStatus.UNCLAIMED);
            device.setAccount(null);
            device.setClaimExpiresAt(null);
            deviceRepository.save(device);
            throw new ConflictException("Enrollment window expired");
        }

        String apiKeyPlain = apiKeyService.generate("iotdev_");

        device.setApiKeyHash(apiKeyService.hash(apiKeyPlain));
        device.setApiKeyPrefix(apiKeyService.extractPrefix(apiKeyPlain));
        device.setClaimedAt(now);
        device.setClaimExpiresAt(null);
        device.setStatus(DeviceStatus.ACTIVE);

        deviceRepository.save(device);

        DeviceClaimResponse response = new DeviceClaimResponse();
        response.setSerialNumber(device.getSerialNumber());
        response.setStatus(device.getStatus());
        response.setApiKeyPlain(apiKeyPlain);

        return response;
    }

    @Transactional
    public void updateStatus(Long deviceId, String newStatus) {
        Device device = deviceRepository.findById(deviceId)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));

        DeviceStatus status = ADMIN_SETTABLE_STATUSES.stream()
            .filter(s -> s.name().equals(newStatus))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Invalid status: " + newStatus));

        device.setStatus(status);
        deviceRepository.save(device);
    }

    @Transactional(readOnly = true)
    public Page<DeviceListResponse> getAll(Long accountId, int page, int size) {
        int safeSize = Math.min(size, 500);
        Pageable pageable = PageRequest.of(page, safeSize);

        return deviceRepository.findByAccountId(accountId, pageable).map(this::toListResponse);
    }

    @Transactional(readOnly = true)
    public DeviceDetailResponse getById(Long deviceId, Long accountId) {
        Device device = deviceRepository.findByIdAndAccountId(deviceId, accountId)
            .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        return toDetailResponse(device);
    }

    private DeviceListResponse toListResponse(Device d) {
        DeviceListResponse r = new DeviceListResponse();
        r.setPublicId(d.getPublicId());
        r.setSerialNumber(d.getSerialNumber());
        r.setName(d.getName());
        r.setStatus(d.getStatus());
        r.setDeviceModelId(d.getDeviceModel().getId());
        r.setDeviceModelName(d.getDeviceModel().getName());
        r.setLocationId(d.getLocation() != null ? d.getLocation().getPublicId() : null);
        return r;
    }

    private DeviceDetailResponse toDetailResponse(Device d) {
        DeviceDetailResponse r = new DeviceDetailResponse();
        r.setPublicId(d.getPublicId());
        r.setSerialNumber(d.getSerialNumber());
        r.setName(d.getName());
        r.setStatus(d.getStatus());
        r.setDeviceModelId(d.getDeviceModel().getId());
        r.setDeviceModelName(d.getDeviceModel().getName());
        r.setLocationId(d.getLocation() != null ? d.getLocation().getPublicId() : null);

        DevicePending pending = devicePendingService.get(d.getId());
        r.setConfigPending(pending.configPending());
        r.setCommandPending(pending.commandPending());
        return r;
    }

    private String generateSerial() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

}