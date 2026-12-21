package io.github.asmitmans.iotbackend.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "device_enrollment")
public class DeviceEnrollment {

    @Id
    @Column(name = "device_id")
    private Long deviceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Column(length = 100)
    private String name;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public DeviceEnrollment() {
    }

    public DeviceEnrollment(Long deviceId, Account account, String name, Instant expiresAt) {
        this.deviceId = deviceId;
        this.account = account;
        this.name = name;
        this.expiresAt = expiresAt;
    }

    public boolean isExpiredAt(Instant now) {
        return now.isAfter(expiresAt);
    }

    public Long getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(Long deviceId) {
        this.deviceId = deviceId;
    }

    public Account getAccount() {
        return account;
    }

    public void setAccount(Account account) {
        this.account = account;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

}