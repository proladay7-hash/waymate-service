package com.waymate.service.garage;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateVehicleRequest {
    @Schema(example = "MT-03", requiredMode = REQUIRED)
    private String name;
    @Schema(example = "321", requiredMode = REQUIRED)
    private Double capacity;
    @Schema(example = "1000", requiredMode = REQUIRED)
    private Integer odo;
    @Schema(example = "2018", requiredMode = REQUIRED)
    private Integer date;
    @Schema(example = "YAMAHA", requiredMode = REQUIRED)
    private String brand;
    @Schema(example = "59A3-249.22", requiredMode = REQUIRED)
    private String plateNumber;
}
