package io.github.asmitmans.iotbackend.dto;

import io.github.asmitmans.iotbackend.dto.account.AccountRegistrationRequest;
import io.github.asmitmans.iotbackend.dto.commandtype.CommandTypeRequest;
import io.github.asmitmans.iotbackend.dto.device.DeviceCommandRequest;
import io.github.asmitmans.iotbackend.dto.device.DeviceEnrollRequest;
import io.github.asmitmans.iotbackend.dto.devicemodel.DeviceModelRequest;
import io.github.asmitmans.iotbackend.dto.location.LocationRequest;
import io.github.asmitmans.iotbackend.dto.measurementtype.MeasurementTypeRequest;
import io.github.asmitmans.iotbackend.dto.user.UserRegistrationRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class RequestLimitsTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    static Stream<Arguments> columnLimits() {
        return Stream.of(Arguments.of(AccountRegistrationRequest.class, "name", 100),
                Arguments.of(CommandTypeRequest.class, "name", 100),
                Arguments.of(CommandTypeRequest.class, "description", 255),
                Arguments.of(DeviceCommandRequest.class, "type", 50),
                Arguments.of(DeviceEnrollRequest.class, "name", 100),
                Arguments.of(DeviceModelRequest.class, "name", 100), Arguments.of(LocationRequest.class, "name", 100),
                Arguments.of(MeasurementTypeRequest.class, "name", 100),
                Arguments.of(MeasurementTypeRequest.class, "siUnit", 20),
                Arguments.of(UserRegistrationRequest.class, "alias", 20),
                Arguments.of(UserRegistrationRequest.class, "names", 100),
                Arguments.of(UserRegistrationRequest.class, "surnames", 100));
    }

    @ParameterizedTest
    @MethodSource("columnLimits")
    void text_isAcceptedUpToTheColumnSize(Class<?> request, String field, int max) {
        assertThat(accepts(request, field, "a".repeat(max))).isTrue();
        assertThat(accepts(request, field, "a".repeat(max + 1))).isFalse();
    }

    @Test
    void measurementType_acceptsOnlyTheCatalogValues() {
        assertThat(accepts(MeasurementTypeRequest.class, "category", "ACTUATOR")).isTrue();
        assertThat(accepts(MeasurementTypeRequest.class, "category", "OTHER")).isFalse();
        assertThat(accepts(MeasurementTypeRequest.class, "category", null)).isFalse();
        assertThat(accepts(MeasurementTypeRequest.class, "dataType", "BOOLEAN")).isTrue();
        assertThat(accepts(MeasurementTypeRequest.class, "dataType", "OTHER")).isFalse();
    }

    private boolean accepts(Class<?> request, String field, Object value) {
        return VALIDATOR.validateValue(request, field, value).isEmpty();
    }

}