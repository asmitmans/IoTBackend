package io.github.asmitmans.iotbackend.service;

import io.github.asmitmans.iotbackend.dto.device.DevicePending;
import io.github.asmitmans.iotbackend.dto.ingest.IngestRequest;
import io.github.asmitmans.iotbackend.dto.ingest.IngestResponse;
import io.github.asmitmans.iotbackend.entity.Device;
import io.github.asmitmans.iotbackend.entity.Measurement;
import io.github.asmitmans.iotbackend.repository.MeasurementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class IngestService {

    private final MeasurementRepository measurementRepository;

    private final DevicePendingService devicePendingService;

    private final ObjectMapper objectMapper;

    public IngestService(MeasurementRepository measurementRepository, DevicePendingService devicePendingService,
            ObjectMapper objectMapper) {
        this.measurementRepository = measurementRepository;
        this.devicePendingService = devicePendingService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public IngestResponse ingest(IngestRequest request, Device device) {

        try {
            objectMapper.readTree(request.getPayload());
        }
        catch (JacksonException e) {
            throw new IllegalArgumentException("Invalid JSON payload: " + e.getOriginalMessage());
        }

        Measurement measurement = new Measurement();
        measurement.setDevice(device);
        measurement.setAccountId(device.getAccount().getId());
        measurement.setRecordedAt(request.getRecordedAt());
        measurement.setPayload(request.getPayload());
        measurement.setSequenceNumber(request.getSequenceNumber());
        measurementRepository.save(measurement);

        DevicePending pending = devicePendingService.get(device.getId());

        IngestResponse response = new IngestResponse();
        response.setStatus("OK");
        response.setConfigPending(pending.configPending());
        response.setCommandPending(pending.commandPending());

        return response;
    }

}