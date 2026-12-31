package com.waymate.service.garage;

import com.waymate.service.common.ForbiddenException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Maintenance records of a vehicle. A record and its items are always stored together or not at all. */
@Service
@RequiredArgsConstructor
@Slf4j
public class MaintenanceService {
    private final MaintenanceHistoryRepository maintenanceHistoryRepository;
    private final VehicleRepository vehicleRepository;

    @Transactional(readOnly = true)
    public List<MaintenanceHistoryResponse> getAllByVehicleId(UUID vehicleId, UUID userId) {
        requireVehicleOwner(vehicleId, userId);
        return MaintenanceHistoryResponse.fromMaintenanceHistories(
                maintenanceHistoryRepository.findByVehicleIdOrderByCreatedAtDesc(vehicleId));
    }

    @Transactional
    public MaintenanceHistoryResponse createMaintenanceHistory(UUID vehicleId, CreateMaintenanceHistoryRequest request, UUID userId) {
        if (vehicleId == null) {
            throw new IllegalArgumentException("Vehicle ID must not be null");
        }
        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found with id: " + vehicleId));
        requireVehicleOwner(vehicleId, userId);

        MaintenanceHistory history = MaintenanceHistory.builder()
                .name(request.getName())
                .total(request.getTotal())
                .location(request.getLocation())
                .vehicle(vehicle)
                .build();
        if (request.getMaintenanceRequests() != null) {
            request.getMaintenanceRequests().stream().filter(Objects::nonNull).forEach(item -> history.addMaintenance(newItem(item)));
        }

        MaintenanceHistory saved = maintenanceHistoryRepository.save(history);
        log.info("Successfully created maintenance history");
        return MaintenanceHistoryResponse.fromMaintenanceHistory(saved);
    }

    @Transactional
    public MaintenanceHistoryResponse updateMaintenanceHistory(UpdateMaintenanceHistoryRequest request, UUID userId) {
        if (request == null || request.getId() == null) {
            throw new IllegalArgumentException("Maintenance history ID must not be null or blank");
        }
        UUID historyId = request.getId();
        MaintenanceHistory history = maintenanceHistoryRepository.findByIdForUpdate(historyId)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance history not found with id: " + historyId));
        requireHistoryOwner(historyId, userId);

        if (!isBlank(request.getName())) {
            history.setName(request.getName().trim());
        }
        if (!isBlank(request.getLocation())) {
            history.setLocation(request.getLocation().trim());
        }
        if (request.getTotal() != null) {
            history.setTotal(request.getTotal());
        }
        if (request.getMaintenanceRequests() != null) {
            replaceItems(history, request.getMaintenanceRequests());
        }

        MaintenanceHistory updated = maintenanceHistoryRepository.saveAndFlush(history);
        log.info("Successfully updated maintenance history id: {}", historyId);
        return MaintenanceHistoryResponse.fromMaintenanceHistory(updated);
    }

    /**
     * Makes the items equal to the request: known items (by id, else by name) are updated, unknown ones added
     * and missing ones deleted, which JPA does by itself when they leave the list.
     */
    private static void replaceItems(MaintenanceHistory history, List<CreateMaintenanceRequest> requested) {
        List<Maintenance> remaining = new ArrayList<>(history.getMaintenances());
        List<Maintenance> added = new ArrayList<>();
        for (CreateMaintenanceRequest item : requested) {
            if (item == null) {
                continue;
            }
            Maintenance existing = findMatch(remaining, item);
            if (existing == null) {
                added.add(newItem(item));
                continue;
            }
            remaining.remove(existing);
            if (!isBlank(item.getName())) {
                existing.setName(item.getName().trim());
            }
            if (item.getPrice() != null) {
                existing.setPrice(item.getPrice());
            }
        }
        history.getMaintenances().removeAll(remaining);
        added.forEach(history::addMaintenance);
    }

    private static Maintenance findMatch(List<Maintenance> candidates, CreateMaintenanceRequest item) {
        return candidates.stream()
                .filter(m -> !isBlank(item.getId()) && m.getId() != null && m.getId().toString().equalsIgnoreCase(item.getId().trim()))
                .findFirst()
                .or(() -> candidates.stream()
                        .filter(m -> !isBlank(item.getName()) && m.getName() != null && m.getName().trim().equalsIgnoreCase(item.getName().trim()))
                        .findFirst())
                .orElse(null);
    }

    private static Maintenance newItem(CreateMaintenanceRequest item) {
        return Maintenance.builder()
                .name(item.getName() != null ? item.getName().trim() : "")
                .price(item.getPrice())
                .build();
    }

    @Transactional
    public void deleteMaintenanceHistory(UUID maintenanceHistoryId, UUID userId) {
        MaintenanceHistory history = maintenanceHistoryRepository.findById(maintenanceHistoryId)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance history not found with id: " + maintenanceHistoryId));
        requireHistoryOwner(maintenanceHistoryId, userId);
        maintenanceHistoryRepository.delete(history);
        log.info("Successfully deleted maintenance history id {} and all associated maintenances", maintenanceHistoryId);
    }

    private void requireVehicleOwner(UUID vehicleId, UUID userId) {
        if (!vehicleRepository.existsByIdAndUserId(vehicleId, userId)) {
            throw new ForbiddenException("This vehicle belongs to another rider.");
        }
    }

    private void requireHistoryOwner(UUID maintenanceHistoryId, UUID userId) {
        if (!maintenanceHistoryRepository.isOwnedBy(maintenanceHistoryId, userId)) {
            throw new ForbiddenException("This maintenance record belongs to another rider.");
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
