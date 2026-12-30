package io.github.asmitmans.iotbackend.dto.account;

import jakarta.validation.constraints.Size;

public class AccountRegistrationRequest {

    @Size(max = 100)
    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

}