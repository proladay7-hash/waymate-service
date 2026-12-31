package com.waymate.service.garage;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class VehicleService {
    private final VehicleRepository vehicleRepository;
    private final RiderDirectory riders;

    public List<VehicleResponse> getAllByUserId(UUID userId) {
        return VehicleResponse.fromVehicles(vehicleRepository.findByUserIdOrderByCreatedAt(userId));
    }

    @Transactional
    public VehicleResponse createVehicle(UUID userId, CreateVehicleRequest request) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID must not be null");
        }
        User user = riders.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        Vehicle vehicle = Vehicle.builder()
                .name(request.getName())
                .brand(request.getBrand())
                .plateNumber(request.getPlateNumber())
                .capacity(request.getCapacity())
                .odo(request.getOdo())
                .date(request.getDate())
                .user(user)
                .build();

        Vehicle saved = vehicleRepository.save(vehicle);
        log.info("Successfully created vehicle");
        return VehicleResponse.fromVehicle(saved);
    }

    @Transactional
    public VehicleResponse updateVehicle(UpdateVehicleRequest request, UUID userId) {
        if (request.getId() == null) {
            throw new IllegalArgumentException("Vehicle ID must not be null");
        }
        Vehicle vehicle = vehicleRepository.findById(request.getId())
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found with id: " + request.getId()));
        requireOwner(request.getId(), userId);

        if (request.getName() != null) vehicle.setName(request.getName());
        if (request.getBrand() != null) vehicle.setBrand(request.getBrand());
        if (request.getPlateNumber() != null) vehicle.setPlateNumber(request.getPlateNumber());
        if (request.getCapacity() != null) vehicle.setCapacity(request.getCapacity());
        if (request.getOdo() != null) vehicle.setOdo(request.getOdo());
        if (request.getDate() != null) vehicle.setDate(request.getDate());

        Vehicle updated = vehicleRepository.save(vehicle);
        log.info("Successfully updated vehicle id {}", updated.getId());
        return VehicleResponse.fromVehicle(updated);
    }

    @Transactional
    public void deleteVehicle(UUID vehicleId, UUID userId) {
        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found with id: " + vehicleId));
        requireOwner(vehicleId, userId);
        // The database deletes the maintenance records with it (ON DELETE CASCADE).
        vehicleRepository.delete(vehicle);
        log.info("Successfully deleted vehicle id {} and all associated maintenance histories and maintenances", vehicleId);
    }

    private void requireOwner(UUID vehicleId, UUID userId) {
        if (!vehicleRepository.existsByIdAndUserId(vehicleId, userId)) {
            throw new ForbiddenException("This vehicle belongs to another rider.");
        }
    }

	/** The first motorcycle of a rider in words, for people who have to recognise it on the road. */
	@Transactional(readOnly = true)
	public Optional<String> describeFirst(UUID userId) {
		return vehicleRepository.findByUserIdOrderByCreatedAt(userId).stream().findFirst()
			.map(v -> "%s %s (%s)".formatted(
				v.getBrand() != null ? v.getBrand() : "",
				v.getName() != null ? v.getName() : "Motorcycle",
				v.getPlateNumber() != null ? v.getPlateNumber() : "No Plate").trim());
	}
}
