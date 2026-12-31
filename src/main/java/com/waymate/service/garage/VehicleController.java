package com.waymate.service.garage;

import com.waymate.service.identity.CurrentUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/vehicle")
@RequiredArgsConstructor
@Tag(name = "Vehicle", description = "Endpoints for managing vehicles")
public class VehicleController {
    private final VehicleService vehicleService;
    private final CurrentUserService currentUser;

    @GetMapping
    @Operation(summary = "Get user vehicles", description = "Get all vehicle by user id.")
    public ResponseEntity<List<VehicleResponse>> getAllByUser(@RequestParam("userId") UUID userId) {
        var response = vehicleService.getAllByUserId(currentUser.requireSelf(userId));
        return ResponseEntity.ok(response);
    }

    @PostMapping
    @Operation(summary = "Create user vehicle", description = "Create a new vehicle for a user by user id.")
    public ResponseEntity<VehicleResponse> createVehicle(@RequestParam("userId") UUID userId, @RequestBody CreateVehicleRequest request) {
        var response = vehicleService.createVehicle(currentUser.requireSelf(userId), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping
    @Operation(summary = "Update user vehicle", description = "Update a vehicle.")
    public ResponseEntity<VehicleResponse> updateVehicle(@RequestBody UpdateVehicleRequest request) {
        var response = vehicleService.updateVehicle(request, currentUser.requireUserId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @DeleteMapping("/{vehicleId}")
    @Operation(summary = "Delete user vehicle", description = "Delete a vehicle.")
    public ResponseEntity<Void> deleteVehicle(@PathVariable("vehicleId") UUID vehicleId) {
        vehicleService.deleteVehicle(vehicleId, currentUser.requireUserId());
        return ResponseEntity.noContent().build();
    }
}
