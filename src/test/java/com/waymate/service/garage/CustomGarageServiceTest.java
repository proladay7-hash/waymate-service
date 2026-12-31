package com.waymate.service.garage;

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
class CustomGarageServiceTest {

	@Mock
	private ShopGearRepository shopGearRepository;

	@Mock
	private VehicleCustomDraftRepository draftRepository;

	@InjectMocks
	private CustomGarageService customGarageService;

	private UUID userId;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
	}

	@Test
	@DisplayName("a new draft always belongs to the signed-in rider")
	void saveDraft_TakesOwnerFromSession() {
		when(draftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
		VehicleCustomDraft request = VehicleCustomDraft.builder().id(UUID.randomUUID()).userId(UUID.randomUUID()).brand("BMW").modelName("S1000RR").build();

		VehicleCustomDraft saved = customGarageService.saveDraft(userId, null, request);

		assertNull(saved.getId(), "the id of the request must not overwrite another draft");
		assertEquals(userId, saved.getUserId());
		assertEquals("BMW S1000RR", saved.getDraftName());
	}

	@Test
	@DisplayName("drafts of others can be neither changed nor deleted")
	void draftsOfOthers_AreRefused() {
		UUID draftId = UUID.randomUUID();
		when(draftRepository.findById(draftId)).thenReturn(Optional.of(VehicleCustomDraft.builder().id(draftId).userId(UUID.randomUUID()).build()));

		assertThrows(IllegalArgumentException.class, () -> customGarageService.saveDraft(userId, draftId, new VehicleCustomDraft()));
		assertThrows(IllegalArgumentException.class, () -> customGarageService.deleteDraft(userId, draftId));
		verify(draftRepository, never()).save(any());
		verify(draftRepository, never()).delete(any());
	}

	@Test
	@DisplayName("getShopGears filters by category and search keyword")
	void getShopGears_Filters() {
		ShopGear gear1 = ShopGear.builder().id("g1").name("Akrapovic Titanium Slip-On").category("EXHAUST").build();
		ShopGear gear2 = ShopGear.builder().id("g2").name("Ohlins Rear Shock").category("SUSPENSION").build();

		when(shopGearRepository.findAll()).thenReturn(List.of(gear1, gear2));

		List<ShopGear> filtered = customGarageService.getShopGears("EXHAUST", null, "Akrapovic");

		assertNotNull(filtered);
		assertEquals(1, filtered.size());
		assertEquals("Akrapovic Titanium Slip-On", filtered.get(0).getName());
	}
}

