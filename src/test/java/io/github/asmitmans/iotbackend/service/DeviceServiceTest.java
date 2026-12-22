package io.github.asmitmans.iotbackend.service;

import io.github.asmitmans.iotbackend.dto.device.DeviceClaimResponse;
import io.github.asmitmans.iotbackend.dto.device.DeviceEnrollResponse;
import io.github.asmitmans.iotbackend.dto.device.DeviceRegistrationRequest;
import io.github.asmitmans.iotbackend.dto.device.DeviceRegistrationResponse;
import io.github.asmitmans.iotbackend.entity.Account;
import io.github.asmitmans.iotbackend.entity.Device;
import io.github.asmitmans.iotbackend.entity.DeviceEnrollment;
import io.github.asmitmans.iotbackend.entity.DeviceModel;
import io.github.asmitmans.iotbackend.entity.DeviceStatus;
import io.github.asmitmans.iotbackend.exception.ConflictException;
import io.github.asmitmans.iotbackend.exception.ResourceNotFoundException;
import io.github.asmitmans.iotbackend.repository.AccountRepository;
import io.github.asmitmans.iotbackend.repository.DeviceEnrollmentRepository;
import io.github.asmitmans.iotbackend.repository.DeviceModelRepository;
import io.github.asmitmans.iotbackend.repository.DeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static io.github.asmitmans.iotbackend.entity.DeviceStatus.ACTIVE;
import static io.github.asmitmans.iotbackend.entity.DeviceStatus.UNCLAIMED;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class DeviceServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static final String SERIAL = "ABCDEFGHJKLMNPQR";

    private static final Long DEVICE_ID = 42L;

    private static final Long MODEL_ID = 7L;

    private static final String SERIAL_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private DeviceModelRepository deviceModelRepository;

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private DevicePendingService devicePendingService;

    @Mock
    private DeviceEnrollmentRepository deviceEnrollmentRepository;

    private DeviceService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new DeviceService(deviceRepository, accountRepository, deviceModelRepository, apiKeyService,
                devicePendingService, deviceEnrollmentRepository, fixedClock);
    }

    // ---------- enroll() ----------

    @Test
    void enroll_fromUnclaimed_savesAFiveMinuteEnrollmentAndLeavesTheDeviceUntouched() {
        Device device = deviceWithStatus(UNCLAIMED);
        Account account = account(1L);
        UUID accountPublicId = UUID.randomUUID();
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(device));
        when(accountRepository.findByPublicId(accountPublicId)).thenReturn(Optional.of(account));
        when(deviceEnrollmentRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());

        DeviceEnrollResponse response = service.enroll(SERIAL, accountPublicId, "Sensor 1");

        DeviceEnrollment saved = capturedSavedEnrollment();
        assertThat(saved.getDeviceId()).isEqualTo(DEVICE_ID);
        assertThat(saved.getAccount()).isSameAs(account);
        assertThat(saved.getName()).isEqualTo("Sensor 1");
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(device.getStatus()).isEqualTo(UNCLAIMED);
        assertThat(device.getAccount()).isNull();
        verify(deviceRepository, never()).save(any());
        assertThat(response.getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(response.getSerialNumber()).isEqualTo(SERIAL);
        assertThat(response.getName()).isEqualTo("Sensor 1");
    }

    @ParameterizedTest
    @EnumSource(value = DeviceStatus.class, names = "UNCLAIMED", mode = EnumSource.Mode.EXCLUDE)
    void enroll_whenDeviceIsNotUnclaimed_throwsConflictAndDoesNotSave(DeviceStatus status) {
        Device device = deviceWithStatus(status);
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(device));

        assertThatThrownBy(() -> service.enroll(SERIAL, UUID.randomUUID(), "Sensor 1"))
            .isInstanceOf(ConflictException.class)
            .hasMessage("Device is not available for enrollment");

        verifyNoInteractions(accountRepository, deviceEnrollmentRepository);
    }

    @Test
    void enroll_whenAnotherAccountHoldsAValidEnrollment_throwsConflictAndDoesNotSave() {
        UUID accountPublicId = UUID.randomUUID();
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(UNCLAIMED)));
        when(accountRepository.findByPublicId(accountPublicId)).thenReturn(Optional.of(account(1L)));
        when(deviceEnrollmentRepository.findById(DEVICE_ID))
            .thenReturn(Optional.of(enrollment(account(2L), NOW.plusSeconds(60))));

        assertThatThrownBy(() -> service.enroll(SERIAL, accountPublicId, "Sensor 1"))
            .isInstanceOf(ConflictException.class)
            .hasMessage("Device is not available for enrollment");

        verify(deviceEnrollmentRepository, never()).save(any());
    }

    @Test
    void enroll_whenAnotherAccountsEnrollmentExpired_replacesIt() {
        Account account = account(1L);
        UUID accountPublicId = UUID.randomUUID();
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(UNCLAIMED)));
        when(accountRepository.findByPublicId(accountPublicId)).thenReturn(Optional.of(account));
        when(deviceEnrollmentRepository.findById(DEVICE_ID))
            .thenReturn(Optional.of(enrollment(account(2L), NOW.minusSeconds(1))));

        service.enroll(SERIAL, accountPublicId, "Sensor 1");

        DeviceEnrollment saved = capturedSavedEnrollment();
        assertThat(saved.getAccount()).isSameAs(account);
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
    }

    @Test
    void enroll_bySameAccountWithAValidEnrollment_renewsTheWindow() {
        Account account = account(1L);
        UUID accountPublicId = UUID.randomUUID();
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(UNCLAIMED)));
        when(accountRepository.findByPublicId(accountPublicId)).thenReturn(Optional.of(account));
        when(deviceEnrollmentRepository.findById(DEVICE_ID))
            .thenReturn(Optional.of(enrollment(account(1L), NOW.plusSeconds(60))));

        service.enroll(SERIAL, accountPublicId, "Sensor 1");

        assertThat(capturedSavedEnrollment().getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
    }

    @Test
    void enroll_whenAccountDoesNotExist_throwsNotFoundAndDoesNotSave() {
        UUID accountPublicId = UUID.randomUUID();
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(UNCLAIMED)));
        when(accountRepository.findByPublicId(accountPublicId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.enroll(SERIAL, accountPublicId, "Sensor 1"))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Account not found");

        verifyNoInteractions(deviceEnrollmentRepository);
    }

    @Test
    void enroll_whenDeviceDoesNotExist_throwsNotFound() {
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.enroll(SERIAL, UUID.randomUUID(), "Sensor 1"))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Device not found");

        verifyNoInteractions(accountRepository, deviceEnrollmentRepository);
    }

    // ---------- claim() ----------

    @Test
    void claim_withAValidEnrollment_activatesAssignsTheEnrollmentAndDeletesIt() {
        Device device = deviceWithStatus(UNCLAIMED);
        Account account = account(1L);
        DeviceEnrollment enrollment = enrollment(account, NOW.plusSeconds(60));
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(device));
        when(deviceEnrollmentRepository.findById(DEVICE_ID)).thenReturn(Optional.of(enrollment));
        givenApiKeyGenerated("iotdev_PLAIN", "HASH", "iotdev_PL");

        DeviceClaimResponse response = service.claim(SERIAL);

        assertThat(device.getStatus()).isEqualTo(ACTIVE);
        assertThat(device.getAccount()).isSameAs(account);
        assertThat(device.getName()).isEqualTo("Sensor 1");
        assertThat(device.getApiKeyHash()).isEqualTo("HASH");
        assertThat(device.getApiKeyPrefix()).isEqualTo("iotdev_PL");
        assertThat(device.getClaimedAt()).isEqualTo(NOW);
        verify(deviceRepository).save(device);
        verify(deviceEnrollmentRepository).delete(enrollment);
        assertThat(response.getApiKeyPlain()).isEqualTo("iotdev_PLAIN");
        assertThat(response.getStatus()).isEqualTo(ACTIVE);
        assertThat(response.getSerialNumber()).isEqualTo(SERIAL);
    }

    @Test
    void claim_exactlyAtExpiry_isStillAccepted() {
        Device device = deviceWithStatus(UNCLAIMED);
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(device));
        when(deviceEnrollmentRepository.findById(DEVICE_ID)).thenReturn(Optional.of(enrollment(account(1L), NOW)));
        givenApiKeyGenerated("iotdev_PLAIN", "HASH", "iotdev_PL");

        service.claim(SERIAL);

        assertThat(device.getStatus()).isEqualTo(ACTIVE);
    }

    @Test
    void claim_whenEnrollmentExpired_throwsConflictAndWritesNothing() {
        Device device = deviceWithStatus(UNCLAIMED);
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(device));
        when(deviceEnrollmentRepository.findById(DEVICE_ID))
            .thenReturn(Optional.of(enrollment(account(1L), NOW.minusSeconds(1))));

        assertThatThrownBy(() -> service.claim(SERIAL)).isInstanceOf(ConflictException.class)
            .hasMessage("Enrollment window expired");

        assertThat(device.getStatus()).isEqualTo(UNCLAIMED);
        assertThat(device.getAccount()).isNull();
        verify(deviceRepository, never()).save(any());
        verify(deviceEnrollmentRepository, never()).delete(any());
        verifyNoInteractions(apiKeyService);
    }

    @Test
    void claim_withoutEnrollment_throwsConflictAndWritesNothing() {
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(UNCLAIMED)));
        when(deviceEnrollmentRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.claim(SERIAL)).isInstanceOf(ConflictException.class)
            .hasMessage("Device is not pending enrollment");

        verify(deviceRepository, never()).save(any());
        verifyNoInteractions(apiKeyService);
    }

    @ParameterizedTest
    @EnumSource(value = DeviceStatus.class, names = "UNCLAIMED", mode = EnumSource.Mode.EXCLUDE)
    void claim_whenDeviceIsNotUnclaimed_throwsConflictAndDoesNotSave(DeviceStatus status) {
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.of(deviceWithStatus(status)));

        assertThatThrownBy(() -> service.claim(SERIAL)).isInstanceOf(ConflictException.class)
            .hasMessage("Device is not pending enrollment");

        verifyNoInteractions(deviceEnrollmentRepository, apiKeyService);
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void claim_whenDeviceDoesNotExist_throwsNotFound() {
        when(deviceRepository.findBySerialNumberForUpdate(SERIAL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.claim(SERIAL)).isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Device not found");

        verifyNoInteractions(deviceEnrollmentRepository, apiKeyService);
    }

    // ---------- updateStatus() ----------

    @ParameterizedTest
    @ValueSource(strings = { "ACTIVE", "INACTIVE" })
    void updateStatus_withAllowedStatus_setsStatusAndSaves(String newStatus) {
        Device device = deviceWithStatus(ACTIVE);
        when(deviceRepository.findById(DEVICE_ID)).thenReturn(Optional.of(device));

        service.updateStatus(DEVICE_ID, newStatus);

        assertThat(device.getStatus().name()).isEqualTo(newStatus);
        verify(deviceRepository).save(device);
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNCLAIMED", "PENDING", "active", "UNKNOWN" })
    void updateStatus_withDisallowedStatus_throwsIllegalArgumentAndDoesNotSave(String newStatus) {
        Device device = deviceWithStatus(ACTIVE);
        when(deviceRepository.findById(DEVICE_ID)).thenReturn(Optional.of(device));

        assertThatThrownBy(() -> service.updateStatus(DEVICE_ID, newStatus))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Invalid status: " + newStatus);

        assertThat(device.getStatus()).isEqualTo(ACTIVE);
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void updateStatus_whenDeviceDoesNotExist_throwsNotFoundAndDoesNotSave() {
        when(deviceRepository.findById(DEVICE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(DEVICE_ID, "ACTIVE"))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Device not found");

        verify(deviceRepository, never()).save(any());
    }

    // ---------- register() ----------

    @Test
    void register_withModel_savesUnclaimedDeviceWithGeneratedSerial() {
        DeviceModel model = new DeviceModel();
        when(deviceModelRepository.findById(MODEL_ID)).thenReturn(Optional.of(model));
        givenSaveReturnsTheSameDevice();

        DeviceRegistrationResponse response = service.register(registrationRequest(MODEL_ID));

        Device saved = capturedSavedDevice();
        assertThat(saved.getSerialNumber()).matches("[" + SERIAL_ALPHABET + "]{16}");
        assertThat(saved.getStatus()).isEqualTo(UNCLAIMED);
        assertThat(saved.getDeviceModel()).isSameAs(model);
        assertThat(saved.getLocation()).isNull();
        assertThat(response.getSerialNumber()).isEqualTo(saved.getSerialNumber());
        assertThat(response.getStatus()).isEqualTo(UNCLAIMED);
    }

    @Test
    void register_whenGeneratedSerialCollides_retriesUntilItIsFree() {
        when(deviceRepository.findBySerialNumber(anyString())).thenReturn(Optional.of(new Device()))
            .thenReturn(Optional.empty());
        when(deviceModelRepository.findById(MODEL_ID)).thenReturn(Optional.of(new DeviceModel()));
        givenSaveReturnsTheSameDevice();

        service.register(registrationRequest(MODEL_ID));

        ArgumentCaptor<String> checkedSerials = ArgumentCaptor.forClass(String.class);
        verify(deviceRepository, times(2)).findBySerialNumber(checkedSerials.capture());
        assertThat(capturedSavedDevice().getSerialNumber()).isEqualTo(checkedSerials.getAllValues().get(1));
    }

    @Test
    void register_whenModelDoesNotExist_throwsNotFoundAndDoesNotSave() {
        when(deviceModelRepository.findById(MODEL_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.register(registrationRequest(MODEL_ID)))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Device model not found");

        verify(deviceRepository, never()).save(any());
    }

    // ---------- helpers ----------
    private Device deviceWithStatus(DeviceStatus status) {
        Device device = new Device();
        device.setId(DEVICE_ID);
        device.setSerialNumber(SERIAL);
        device.setStatus(status);
        return device;
    }

    private Account account(Long id) {
        Account account = new Account();
        account.setId(id);
        return account;
    }

    private DeviceEnrollment enrollment(Account account, Instant expiresAt) {
        return new DeviceEnrollment(DEVICE_ID, account, "Sensor 1", expiresAt);
    }

    private DeviceEnrollment capturedSavedEnrollment() {
        ArgumentCaptor<DeviceEnrollment> saved = ArgumentCaptor.forClass(DeviceEnrollment.class);
        verify(deviceEnrollmentRepository).save(saved.capture());
        return saved.getValue();
    }

    private void givenApiKeyGenerated(String plain, String hash, String prefix) {
        when(apiKeyService.generate("iotdev_")).thenReturn(plain);
        when(apiKeyService.hash(plain)).thenReturn(hash);
        when(apiKeyService.extractPrefix(plain)).thenReturn(prefix);
    }

    private DeviceRegistrationRequest registrationRequest(Long modelId) {
        DeviceRegistrationRequest request = new DeviceRegistrationRequest();
        request.setDeviceModelId(modelId);
        return request;
    }

    private void givenSaveReturnsTheSameDevice() {
        when(deviceRepository.save(any(Device.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Device capturedSavedDevice() {
        ArgumentCaptor<Device> saved = ArgumentCaptor.forClass(Device.class);
        verify(deviceRepository).save(saved.capture());
        return saved.getValue();
    }

}