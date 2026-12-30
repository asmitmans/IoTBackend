package io.github.asmitmans.iotbackend.security;

import io.github.asmitmans.iotbackend.entity.Device;
import io.github.asmitmans.iotbackend.entity.DeviceStatus;
import io.github.asmitmans.iotbackend.repository.DeviceRepository;
import io.github.asmitmans.iotbackend.service.ApiKeyService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApiKeyAuthFilterTest {

    private static final Long DEVICE_ID = 1L;

    private static final String API_KEY = "iotdev_test";

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private ApiKeyService apiKeyService;

    private final CacheManager cacheManager = new ConcurrentMapCacheManager("deviceAuth");

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deviceDeactivatedWhileItsKeyIsVerified_isRejectedAndNotCached() throws Exception {
        when(apiKeyService.extractPrefix(API_KEY)).thenReturn("prefix");
        when(apiKeyService.verify(API_KEY, "hash")).thenReturn(true);
        when(deviceRepository.findByApiKeyPrefix("prefix")).thenReturn(List.of(device(DeviceStatus.ACTIVE)));
        when(deviceRepository.findById(DEVICE_ID)).thenReturn(Optional.of(device(DeviceStatus.INACTIVE)));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "ApiKey " + API_KEY);
        new ApiKeyAuthFilter(deviceRepository, apiKeyService, cacheManager).doFilter(request,
                new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(cacheManager.getCache("deviceAuth").get(API_KEY)).isNull();
    }

    private Device device(DeviceStatus status) {
        Device device = new Device();
        device.setId(DEVICE_ID);
        device.setApiKeyHash("hash");
        device.setStatus(status);
        return device;
    }

}