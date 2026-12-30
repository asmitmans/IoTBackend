package io.github.asmitmans.iotbackend.dto.measurementtype;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class MeasurementTypeRequest {

    @NotBlank
    @Size(max = 100)
    private String name;

    @Size(max = 20)
    private String siUnit;

    @NotBlank
    @Pattern(regexp = "SENSOR|ACTUATOR|STATUS", message = "must be SENSOR, ACTUATOR or STATUS")
    private String category;

    @NotBlank
    @Pattern(regexp = "DOUBLE|INTEGER|BOOLEAN|STRING", message = "must be DOUBLE, INTEGER, BOOLEAN or STRING")
    private String dataType;

    public MeasurementTypeRequest() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSiUnit() {
        return siUnit;
    }

    public void setSiUnit(String siUnit) {
        this.siUnit = siUnit;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getDataType() {
        return dataType;
    }

    public void setDataType(String dataType) {
        this.dataType = dataType;
    }

}
