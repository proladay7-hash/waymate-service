package com.waymate.service.garage;

import com.waymate.service.common.ForbiddenException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MaintenanceServiceTest {

	@Mock
	private MaintenanceHistoryRepository maintenanceHistoryRepository;

	@Mock
	private VehicleRepository vehicleRepository;

	@InjectMocks
	private MaintenanceService maintenanceService;

	private final UUID userId = UUID.randomUUID();
	private UUID vehicleId;
	private UUID historyId;
	private Vehicle vehicle;
	private MaintenanceHistory history;

	@BeforeEach
	void setUp() {
		vehicleId = UUID.randomUUID();
		historyId = UUID.randomUUID();

		vehicle = Vehicle.builder()
			.id(vehicleId)
			.name("Kawasaki Ninja ZX-10R")
			.build();

		history = MaintenanceHistory.builder()
			.id(historyId)
			.name("5,000 km Periodic Service")
			.total(2500000.0)
			.location("Kawasaki MaxMoto Saigon")
			.vehicle(vehicle)
			.build();
		history.addMaintenance(Maintenance.builder().id(UUID.randomUUID()).name("Motul 300V Oil Change").price(1200000.0).build());
		history.addMaintenance(Maintenance.builder().id(UUID.randomUUID()).name("Chain cleaning").price(100000.0).build());
	}

	@Test
	@DisplayName("getAllByVehicleId returns maintenance history list")
	void getAllByVehicleId_Success() {
		when(vehicleRepository.existsByIdAndUserId(vehicleId, userId)).thenReturn(true);
		when(maintenanceHistoryRepository.findByVehicleIdOrderByCreatedAtDesc(vehicleId)).thenReturn(List.of(history));

		List<MaintenanceHistoryResponse> list = maintenanceService.getAllByVehicleId(vehicleId, userId);

		assertNotNull(list);
		assertEquals(1, list.size());
		assertEquals("5,000 km Periodic Service", list.get(0).getName());
	}

	@Test
	@DisplayName("createMaintenanceHistory creates record for valid vehicle")
	void createMaintenanceHistory_Success() {
		CreateMaintenanceHistoryRequest request = CreateMaintenanceHistoryRequest.builder()
			.name("Brake Pad & Fluid Replacement")
			.total(1800000.0)
			.location("Brembo Service Shop")
			.maintenanceRequests(List.of(
				CreateMaintenanceRequest.builder().name("Brembo SC Sintered Pads").price(1500000.0).build()
			))
			.build();

		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.of(vehicle));
		when(vehicleRepository.existsByIdAndUserId(vehicleId, userId)).thenReturn(true);
		when(maintenanceHistoryRepository.save(any(MaintenanceHistory.class))).thenAnswer(inv -> inv.getArgument(0));

		MaintenanceHistoryResponse response = maintenanceService.createMaintenanceHistory(vehicleId, request, userId);

		assertNotNull(response);
		assertEquals("Brake Pad & Fluid Replacement", response.getName());
		verify(maintenanceHistoryRepository).save(any(MaintenanceHistory.class));
	}

	@Test
	@DisplayName("createMaintenanceHistory throws when vehicle not found")
	void createMaintenanceHistory_VehicleNotFound() {
		CreateMaintenanceHistoryRequest request = CreateMaintenanceHistoryRequest.builder().name("Service").build();
		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.empty());

		assertThrows(IllegalArgumentException.class, () -> maintenanceService.createMaintenanceHistory(vehicleId, request, userId));
	}

	@Test
	@DisplayName("updateMaintenanceHistory updates the record, keeps known items, adds new ones and drops the rest")
	void updateMaintenanceHistory_Success() {
		UpdateMaintenanceHistoryRequest request = UpdateMaintenanceHistoryRequest.builder()
			.id(historyId)
			.name("Updated Service Name")
			.total(3000000.0)
			.maintenanceRequests(List.of(
				CreateMaintenanceRequest.builder().name("motul 300v oil change").price(1300000.0).build(),
				CreateMaintenanceRequest.builder().name("Air filter").price(200000.0).build()
			))
			.build();
		UUID oilId = history.getMaintenances().getFirst().getId();

		when(maintenanceHistoryRepository.findByIdForUpdate(historyId)).thenReturn(Optional.of(history));
		when(maintenanceHistoryRepository.isOwnedBy(historyId, userId)).thenReturn(true);
		when(maintenanceHistoryRepository.saveAndFlush(any(MaintenanceHistory.class))).thenAnswer(inv -> inv.getArgument(0));

		MaintenanceHistoryResponse updated = maintenanceService.updateMaintenanceHistory(request, userId);

		assertNotNull(updated);
		assertEquals("Updated Service Name", updated.getName());
		assertEquals(3000000.0, updated.getTotal());
		assertEquals(List.of("motul 300v oil change", "Air filter"), updated.getMaintenances().stream().map(MaintenanceResponse::getName).toList());
		assertEquals(oilId, updated.getMaintenances().getFirst().getId(), "a known item is updated, not replaced");
	}

	@Test
	@DisplayName("deleteMaintenanceHistory deletes history record")
	void deleteMaintenanceHistory_Success() {
		when(maintenanceHistoryRepository.findById(historyId)).thenReturn(Optional.of(history));
		when(maintenanceHistoryRepository.isOwnedBy(historyId, userId)).thenReturn(true);

		maintenanceService.deleteMaintenanceHistory(historyId, userId);

		verify(maintenanceHistoryRepository).delete(history);
	}

	@Test
	@DisplayName("another rider's maintenance records are off limits")
	void otherRider_IsForbidden() {
		when(maintenanceHistoryRepository.findById(historyId)).thenReturn(Optional.of(history));

		assertThrows(ForbiddenException.class, () -> maintenanceService.getAllByVehicleId(vehicleId, userId));
		assertThrows(ForbiddenException.class, () -> maintenanceService.deleteMaintenanceHistory(historyId, userId));
		verify(maintenanceHistoryRepository, never()).delete(any());
	}
}
