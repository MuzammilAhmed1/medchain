package com.medchain.coldchain.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateThresholdsRequest {
    private String medicineCategory;

    @NotNull(message = "minTemp is required")
    private Double minTemp;

    @NotNull(message = "maxTemp is required")
    private Double maxTemp;

    @NotNull(message = "minHumidity is required")
    private Double minHumidity;

    @NotNull(message = "maxHumidity is required")
    private Double maxHumidity;
}
