package com.waymate.service.garage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service handling the 3D Vehicle Custom Studio, Virtual Shop (upgrade gears),
 * and Vehicle Upgrade Draft persistence.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomGarageService {

	private final ShopGearRepository shopGearRepository;
	private final VehicleCustomDraftRepository draftRepository;

	/**
	 * Adds the parts of the catalogue that the database does not have yet, so a new version of the app brings its new parts along.
	 */
	@EventListener(ApplicationReadyEvent.class)
	public void seedVirtualShopGearsOnStartup() {
		try {
			Set<String> known = shopGearRepository.findAll().stream().map(ShopGear::getId).collect(Collectors.toSet());
			List<ShopGear> missing = buildShopGears().stream().filter(gear -> !known.contains(gear.getId())).toList();
			if (missing.isEmpty()) {
				log.info("[CustomGarageService] Virtual Shop already contains {} gears.", known.size());
				return;
			}
			shopGearRepository.saveAll(missing);
			log.info("[CustomGarageService] Added {} Virtual Shop upgrade gears", missing.size());
		} catch (Exception e) {
			log.warn("[CustomGarageService] Could not auto-seed virtual shop gears on startup: {}", e.getMessage());
		}
	}

	/**
	 * Query virtual shop gears with optional category, vehicleType, and keyword filters.
	 */
	public List<ShopGear> getShopGears(String category, String vehicleType, String search) {
		List<ShopGear> all = shopGearRepository.findAll();
		if (all.isEmpty()) {
			all = buildShopGears();
			try {
				shopGearRepository.saveAll(all);
			} catch (Exception ignored) {}
		}

		return all.stream()
			.filter(g -> !Boolean.TRUE.equals(g.getIsDeleted()))
			.filter(g -> {
				if (category == null || category.isBlank() || "ALL".equalsIgnoreCase(category)) {
					return true;
				}
				return category.equalsIgnoreCase(g.getCategory());
			})
			.filter(g -> {
				if (vehicleType == null || vehicleType.isBlank() || "ALL".equalsIgnoreCase(vehicleType)) {
					return true;
				}
				return "ALL".equalsIgnoreCase(g.getVehicleType()) || vehicleType.equalsIgnoreCase(g.getVehicleType());
			})
			.filter(g -> {
				if (search == null || search.isBlank()) {
					return true;
				}
				String q = search.trim().toLowerCase(Locale.ROOT);
				return (g.getName() != null && g.getName().toLowerCase(Locale.ROOT).contains(q))
					|| (g.getBrand() != null && g.getBrand().toLowerCase(Locale.ROOT).contains(q))
					|| (g.getCategory() != null && g.getCategory().toLowerCase(Locale.ROOT).contains(q))
					|| (g.getDescription() != null && g.getDescription().toLowerCase(Locale.ROOT).contains(q));
			})
			.sorted(Comparator.comparing(ShopGear::getId))
			.collect(Collectors.toList());
	}

	/**
	 * Fetch all saved 3D vehicle customization drafts for a user.
	 */
	public List<VehicleCustomDraft> getUserDrafts(UUID userId) {
		return draftRepository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
			.filter(d -> !Boolean.TRUE.equals(d.getIsDeleted()))
			.collect(Collectors.toList());
	}

	/**
	 * Saves a draft of this rider.
	 *
	 * @param draftId the draft to replace, or null for a new one
	 */
	@Transactional
	public VehicleCustomDraft saveDraft(UUID userId, UUID draftId, VehicleCustomDraft draft) {
		if (draftId != null) {
			VehicleCustomDraft existing = requireOwnDraft(userId, draftId);
			draft.setCreatedAt(existing.getCreatedAt());
		}
		draft.setId(draftId);
		draft.setUserId(userId);
		draft.setIsDeleted(false);
		if (draft.getDraftName() == null || draft.getDraftName().isBlank()) {
			draft.setDraftName((draft.getBrand() != null ? draft.getBrand() + " " : "")
				+ (draft.getModelName() != null ? draft.getModelName() : "Custom Build"));
		}
		return draftRepository.save(draft);
	}

	@Transactional
	public void deleteDraft(UUID userId, UUID draftId) {
		draftRepository.delete(requireOwnDraft(userId, draftId));
	}

	/** A draft of somebody else is reported like a missing one. */
	private VehicleCustomDraft requireOwnDraft(UUID userId, UUID draftId) {
		return draftRepository.findById(draftId)
			.filter(draft -> userId.equals(draft.getUserId()))
			.orElseThrow(() -> new IllegalArgumentException("This draft does not exist."));
	}

	private ShopGear gear(
		String id, String name, String brand, String category, String vehicleType,
		String compatibleModels, long priceVnd, double hpGain, double torqueGain,
		double weightDeltaKg, int soundDb, String soundProfile, String colorHex,
		String rarity, String description, String descriptionVie
	) {
		return ShopGear.builder()
			.id(id)
			.name(name)
			.brand(brand)
			.category(category)
			.vehicleType(vehicleType)
			.compatibleModels(compatibleModels)
			.priceVnd(priceVnd)
			.hpGain(hpGain)
			.torqueGain(torqueGain)
			.weightDeltaKg(weightDeltaKg)
			.soundDb(soundDb)
			.soundProfile(soundProfile)
			.colorHex(colorHex)
			.rarity(rarity)
			.description(description)
			.descriptionVie(descriptionVie)
			.build();
	}

	public List<ShopGear> buildShopGears() {
		List<ShopGear> list = new ArrayList<>();

		// ==================== 1. EXHAUST SYSTEMS (18 ITEMS) ====================
		list.add(gear("gear-001", "Akrapovič Racing Line Titanium Full System", "Akrapovič", "EXHAUST", "BIKE",
			"All Superbikes & Hypernaked (S1000RR, R1, MT-09, CBR1000RR-R, ZX-10R)", 38500000L, 8.5, 6.4, -4.2, 108, "akrapovic_titanium", "#38BDF8", "LEGENDARY",
			"Full hydroformed titanium race headers with hexagonal carbon end-cap. Delivers deep resonant bass idle and crisp WSBK top-end scream.",
			"Full cổ pô Titanium kết hợp lon pô Carbon lục giác Akrapovič chính hãng. Âm trầm ấm ở tua thấp và gào uy lực ở tua cao."));
		list.add(gear("gear-002", "Akrapovič Slip-On Line Carbon Hexagonal", "Akrapovič", "EXHAUST", "BIKE",
			"Universal Sport & Naked Bikes (MT-03, R3, CB650R, CBR650R, Ninja 400/650)", 18900000L, 3.4, 2.8, -2.1, 104, "akrapovic_titanium", "#0EA5E9", "EPIC",
			"Handcrafted carbon fiber muffler sleeve with removable dB killer. Sharpens throttle response and sheds 2.1kg.",
			"Lon pô Akrapovič sợi Carbon dệt thủ công kèm tiêu âm tháo rời, giúp nhẹ xe và vặn ga nhạy hơn."));
		list.add(gear("gear-003", "Akrapovič Evolution Line WSBK Conical Shorty", "Akrapovič", "EXHAUST", "BIKE",
			"BMW S1000RR, Ducati Panigale V4, Aprilia RSV4, Yamaha YZF-R1M", 56000000L, 11.2, 8.1, -5.1, 113, "akrapovic_titanium", "#0284C7", "LEGENDARY",
			"Flagship WorldSBK titanium evolution exhaust with blue heat-anodized titanium collectors and aggressive overrun flames.",
			"Hệ thống pô đua đỉnh cao chuẩn WSBK bằng Titanium siêu nhẹ, lên màu xanh tím khi nóng và nổ bỏ máy cực rát."));
		list.add(gear("gear-004", "Austin Racing GP1R Inconel De-Cat Shorty", "Austin Racing", "EXHAUST", "BIKE",
			"BMW S1000RR, Kawasaki ZX-10R, Yamaha R1, Ducati V4, KTM 1290/1390", 34500000L, 9.8, 7.2, -4.8, 116, "austin_gp1r", "#F97316", "LEGENDARY",
			"Ultra-compact British MotoGP-inspired Inconel & Titanium shorty cannon with laser-etched logo and ferocious 116dB bark.",
			"Pô đút gầm rút gọn chuẩn MotoGP từ Anh Quốc bằng vật liệu Inconel & Titanium, âm thanh gầm rú 116dB cực kỳ uy lực."));
		list.add(gear("gear-005", "Austin Racing GP3 Belly-Exit Titanium", "Austin Racing", "EXHAUST", "BIKE",
			"Yamaha MT-09, MT-10, Honda CB650R, CB1000R, Triumph Street Triple", 31200000L, 8.2, 6.0, -4.3, 114, "austin_gp1r", "#EA580C", "EPIC",
			"Underbelly GP3 race resonance chamber crafted from aerospace titanium with orange anodized tip mesh.",
			"Pô đút gầm Austin Racing GP3 tích hợp bầu cộng hưởng Titanium và lưới tổ ong cam đặc trưng."));
		list.add(gear("gear-006", "Austin Racing V3 Mini Titanium Slash-Cut", "Austin Racing", "EXHAUST", "BIKE",
			"All Sport & Naked Bikes (MT-03, R7, ZX-6R, GSX-R750, Monster)", 27800000L, 7.6, 5.5, -3.9, 115, "austin_gp1r", "#FB923C", "EPIC",
			"200mm V3 Mini carbon-titanium canister engineered for maximum ground clearance and rapid flame-spitting deceleration pops.",
			"Lon pô ngắn V3 Mini 200mm bọc Carbon-Titanium cho góc nghiêng ôm cua tối đa và tiếng nổ backfire giòn giã."));
		list.add(gear("gear-007", "Yoshimura R-11 Dual-Exit Titanium Blue", "Yoshimura", "EXHAUST", "BIKE",
			"Suzuki GSX-R1000R, Hayabusa, Honda CBR650R, Kawasaki ZX-6R, Yamaha R6", 21500000L, 5.6, 4.3, -2.8, 105, "yoshimura_r11", "#EF4444", "EPIC",
			"Iconic Japanese Suzuka 8-Hours tapered triangular muffler with dual carbon exit ports and blued titanium sleeve.",
			"Tuyệt phẩm Yoshimura R-11 2 lỗ thoát khí Carbon, vỏ Titanium xanh lửa mang âm hưởng đường đua Suzuka 8 Giờ."));
		list.add(gear("gear-008", "Yoshimura Alpha T Works Finish Full System", "Yoshimura", "EXHAUST", "BIKE",
			"Yamaha MT-03, YZF-R3, MT-07, R7, Suzuki GSX-8S, Honda CBR500R", 29900000L, 7.4, 5.8, -3.6, 107, "yoshimura_r11", "#DC2626", "LEGENDARY",
			"Yoshimura USA Works Finish stainless/titanium full system that develops a bronze-gold patina under heat cycles.",
			"Full system Yoshimura Alpha T xử lý bề mặt Works Finish tự chuyển màu vàng đồng sau khi vận hành nhiệt độ cao."));
		list.add(gear("gear-009", "Yoshimura AT2 Street Series Matte Carbon", "Yoshimura", "EXHAUST", "BIKE",
			"Kawasaki Ninja 400, Z400, ZX-4RR, Honda CB500X, Yamaha R15/R3", 19400000L, 4.9, 3.9, -2.4, 106, "yoshimura_r11", "#B91C1C", "RARE",
			"Aggressive angular matte carbon end-cap design with precision TIG welds and crisp high-RPM scream.",
			"Lon pô Yoshimura AT2 đầu cắt vát Carbon nhám mạnh mẽ, mối hàn TIG tinh xảo, âm thanh thanh thoát."));
		list.add(gear("gear-010", "SC-Project CR-T Titanium Mesh MotoGP Cannon", "SC-Project", "EXHAUST", "BIKE",
			"Aprilia RSV4, Tuono V4, BMW S1000RR, Ducati Streetfighter V4, Yamaha R1", 26500000L, 9.1, 6.7, -4.5, 115, "sc_project_crt", "#A855F7", "LEGENDARY",
			"Born in Moto2 & MotoGP: ultra-short open titanium cone with titanium flame-arrestor mesh grid.",
			"Huyền thoại lon pô SC-Project CR-T lưới Titanium chuẩn MotoGP, âm thanh nổ vang dội đặc trưng."));
		list.add(gear("gear-011", "SC-Project S1 Titanium Conical Carbon Cap", "SC-Project", "EXHAUST", "BIKE",
			"Ducati Monster, Hypermotard, Triumph Speed Triple, Honda CB1000R, MT-09", 22800000L, 5.8, 4.5, -3.1, 111, "sc_project_crt", "#9333EA", "EPIC",
			"Sleek Italian conical titanium body fused with a matte carbon fiber outlet cap for a balanced street/track tone.",
			"Thiết kế hình nón Titanium Ý kết hợp chụp đuôi Carbon nhám, cân bằng hoàn hảo giữa đi phố và chạy track."));
		list.add(gear("gear-012", "Termignoni 4Uscite Full Underseat Quad Race", "Termignoni", "EXHAUST", "BIKE",
			"Ducati Panigale V4, V4S, V4R, Streetfighter V4", 64000000L, 10.5, 7.9, -4.0, 110, "termignoni_race", "#E11D48", "LEGENDARY",
			"Four-exit titanium/carbon underseat + belly race exhaust engineered specifically for V4 desmodromic engines.",
			"Siêu phẩm 4 họng xả Termignoni 4Uscite kết hợp đút gầm và đút đuôi, tối ưu công suất cho động cơ V4."));
		list.add(gear("gear-013", "Termignoni Relevance Carbon Titanium Slip-On", "Termignoni", "EXHAUST", "BIKE",
			"Yamaha R3, MT-03, MT-07, Ducati Scrambler, Monster 821/937", 24500000L, 5.2, 4.1, -2.6, 107, "termignoni_race", "#BE123C", "EPIC",
			"Classic Italian racing heritage muffler with full carbon weave sleeve and throaty midrange punch.",
			"Lon pô Termignoni Relevance bọc sợi Carbon toàn phần, mang lại tiếng nổ trầm lực ở dải tua trung."));
		list.add(gear("gear-014", "Arrow Pro-Race Nichrom Dark Moto2", "Arrow", "EXHAUST", "BIKE",
			"Honda CBR650R, CB650R, Yamaha MT-03, R3, KTM Duke 390/790", 14800000L, 4.8, 3.6, -2.7, 109, "arrow_pro", "#F59E0B", "RARE",
			"Trumpet-shaped Moto2 megaphone in black-anodized Nichrom stainless alloy.",
			"Pô loa kèn Arrow Pro-Race hợp kim Nichrom đen nhám phong cách Moto2 gọn gàng."));
		list.add(gear("gear-015", "Two Brothers Racing S1R Black Series Carbon", "Two Brothers", "EXHAUST", "BIKE",
			"Kawasaki ZX-6R, Ninja 650, Honda CBR600RR, Yamaha R7, Suzuki GSX-S750", 16500000L, 5.1, 4.0, -2.9, 110, "twobrothers_s1r", "#10B981", "RARE",
			"Teflon-coated magnesium end-cap with spiral-wound perforated core for unmistakable American superbike growl.",
			"Lon pô Two Brothers S1R Black Series chụp đuôi Magie phủ Teflon, âm thanh trầm hùng kiểu Mỹ."));
		list.add(gear("gear-016", "Akrapovič Evolution Line Titanium Car Cat-Back", "Akrapovič", "EXHAUST", "CAR",
			"BMW M3/M4, Porsche 911 GT3, Golf R, Audi RS3/RS6, Ford Ranger Raptor", 98000000L, 18.5, 24.0, -9.4, 106, "hks_hi_power", "#38BDF8", "LEGENDARY",
			"Ultra-lightweight cast titanium exhaust valves and quad carbon fiber tailpipes for performance cars and trucks.",
			"Hệ thống pô ô tô Akrapovič Evolution Titanium tích hợp van đóng mở điện tử và 4 chụp pô Carbon."));
		list.add(gear("gear-017", "HKS Hi-Power Spec-L II Burnt Titanium Dual", "HKS", "EXHAUST", "CAR",
			"Subaru WRX STI, Nissan GT-R, Toyota GR86/Supra, Civic Type R, Mazda3", 45000000L, 15.2, 19.5, -7.8, 108, "hks_hi_power", "#6366F1", "EPIC",
			"JDM legend with ultra-thin stainless piping and replaceable burnt-blue titanium dual tail covers.",
			"Huyền thoại JDM HKS Hi-Power Spec-L II với chụp pô đôi Titanium khò xanh, giải phóng công suất turbo."));
		list.add(gear("gear-018", "Borla ATAK Valved Quad Carbon-Tip Exhaust", "Borla", "EXHAUST", "CAR",
			"Ford Ranger Wildtrak/Raptor, Mustang GT, F-150, Chevrolet Camaro, BMW M", 62000000L, 21.0, 28.0, -6.5, 112, "borla_atak", "#EF4444", "LEGENDARY",
			"Acoustically-Tuned Applied Kinetics technology delivering zero cabin drone and a ferocious wide-open throttle roar.",
			"Công nghệ khuếch đại âm học Borla ATAK từ Mỹ cho tiếng gầm uy lực khi đạp thốc ga nhưng không ù khoang lái."));

		// ==================== 2. COLOR & LIVERY WRAPS (12 ITEMS) ====================
		list.add(gear("gear-019", "BMW M Motorsport Tri-Color Factory Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 12500000L, 0.0, 0.0, 0.0, 95, "stock", "#0066B1", "LEGENDARY",
			"Iconic BMW M Racing Blue, Dark Navy, and Motorsport Red gloss ceramic wrap with UV clear coat.",
			"Bộ tem trùm & sơn phủ Ceramic 3 màu BMW M Motorsport (Xanh M, Tím Navy, Đỏ Đua) bóng gương."));
		list.add(gear("gear-020", "Ducati Corse Rosso Red Metallic Paint", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 9500000L, 0.0, 0.0, 0.0, 95, "stock", "#E11D48", "EPIC",
			"Deep Italian racing crimson red with subtle gold metallic flake under direct sunlight.",
			"Màu sơn Đỏ Ducati Corse ánh kim lấp lánh dưới nắng chuẩn phong cách đường đua Mugello."));
		list.add(gear("gear-021", "Kawasaki KRT Acid Lime Racing Green", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 9500000L, 0.0, 0.0, 0.0, 95, "stock", "#22C55E", "EPIC",
			"High-visibility factory WorldSBK lime green with honeycomb carbon accent stripes.",
			"Xanh lá KRT Acid Lime nổi bật chuẩn đội đua Kawasaki WorldSBK kết hợp họa tiết tổ ong."));
		list.add(gear("gear-022", "Stealth Forged Matte Carbon Body Kit Wrap", "3M 2080 Series", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 14000000L, 0.0, 0.0, -0.5, 95, "stock", "#1E293B", "LEGENDARY",
			"Full-body forged matte carbon texture wrap for a stealth fighter jet appearance.",
			"Dán đổi màu full xe chất liệu Carbon Đúc (Forged Carbon) đen nhám tàng hình cực ngầu."));
		list.add(gear("gear-023", "Yamaha Factory GP Deep Racing Blue", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 9000000L, 0.0, 0.0, 0.0, 95, "stock", "#1D4ED8", "PRO",
			"Factory Monster Energy Yamaha MotoGP metallic cobalt blue finish.",
			"Màu xanh GP Yamaha Factory ánh kim sâu thẳm và thể thao."));
		list.add(gear("gear-024", "Austin Papaya Track Edition Orange", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 10500000L, 0.0, 0.0, 0.0, 95, "stock", "#F97316", "EPIC",
			"McLaren & KTM inspired high-gloss papaya orange with satin black aero contrast.",
			"Cam Papaya thể thao lấy cảm hứng từ đường đua F1 và KTM Factory Racing."));
		list.add(gear("gear-025", "Nardo Grey RS Track Satin Finish", "Inozetek", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 11000000L, 0.0, 0.0, 0.0, 95, "stock", "#64748B", "EPIC",
			"Ultra-smooth non-metallic chalk grey wrap favored on modern European superbikes and GT cars.",
			"Xám xi măng Nardo Grey siêu mịn mang phong cách châu Âu hiện đại."));
		list.add(gear("gear-026", "Midnight Purple III Chameleon Flip Paint", "House of Kolor", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 18000000L, 0.0, 0.0, 0.0, 95, "stock", "#7C3AED", "LEGENDARY",
			"Color-shifting multi-stage pearl that transitions from deep violet to cyan and gold at different viewing angles.",
			"Sơn đổi màu Chameleon Midnight Purple III chuyển sắc Tím - Xanh Cyan - Vàng Đồng theo góc nhìn 3D."));
		list.add(gear("gear-027", "Championship Pearl White & Red Type-R Spec", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 9500000L, 0.0, 0.0, 0.0, 95, "stock", "#F8FAFC", "PRO",
			"Suzuka heritage pearl white paintwork paired with racing red pinstripe highlights.",
			"Trắng Ngọc Trai Championship kết hợp chỉ đỏ thể thao tinh tế."));
		list.add(gear("gear-028", "Petronas Cyber Teal & AMG Petronas Silver", "Inozetek", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 11500000L, 0.0, 0.0, 0.0, 95, "stock", "#06B6D4", "EPIC",
			"Electric turquoise cyan metallic finish inspired by night-race floodlit circuits.",
			"Xanh Ngọc Petronas Cyber Teal phát sáng nổi bật dưới ánh đèn đêm."));
		list.add(gear("gear-029", "24K Gold Leaf & Obsidian Heritage Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 16500000L, 0.0, 0.0, 0.0, 95, "stock", "#EAB308", "LEGENDARY",
			"Jet black piano lacquer contrasted with brushed 24K gold leaf stripes and wheel accents.",
			"Phối màu Đen Piano kết hợp tem lá Vàng 24K sang trọng và quyền lực."));
		list.add(gear("gear-030", "Acid Volt Valentino 46 Neon Yellow", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 10000000L, 0.0, 0.0, 0.0, 95, "stock", "#A3E635", "EPIC",
			"Fluorescent high-impact VR46 neon yellow-green track livery.",
			"Vàng chanh dạ quang VR46 cực kỳ bắt mắt trên cả đường phố lẫn đường đua."));

		// ==================== 3. MIRRORS & MIRROR DELETE KITS (10 ITEMS) ====================
		list.add(gear("gear-031", "Rizoma Stealth Aero Winglet Mirrors", "Rizoma", "MIRROR", "BIKE",
			"All Supersport & Naked Bikes (S1000RR, Panigale, R1, MT-09, CBR650R)", 11800000L, 0.4, 0.0, -0.6, 95, "stock", "#1E293B", "LEGENDARY",
			"Billet aluminum mirrors that fold flat into aerodynamic downforce winglets (4kg downforce at 300km/h) or flip open as mirrors.",
			"Gương cánh gió khí động học Rizoma Stealth: khi gập lại biến thành cánh gió ép đầu xe, khi mở ra là gương chiếu hậu."));
		list.add(gear("gear-032", "CNC Racing Billet Mirror Block-Off Plates (Mirror Delete)", "CNC Racing", "MIRROR", "BIKE",
			"All Supersport Fairing Bikes", 1850000L, 0.2, 0.0, -0.9, 95, "stock", "#EF4444", "PRO",
			"Track-day mirror removal kit: machined anodized aluminum plates that seal fairing mirror mounts for zero drag.",
			"Bộ ốp che chân gương CNC Racing giúp tháo bỏ hoàn toàn gương zin khi chạy sân đua (Ride 4 Track Spec)."));
		list.add(gear("gear-033", "Rizoma Veloce L Sport Mirrors w/ Integrated LED", "Rizoma", "MIRROR", "BIKE",
			"All Sport & Naked Bikes", 9200000L, 0.0, 0.0, -0.4, 95, "stock", "#334155", "EPIC",
			"Aerodynamic 3D-machined aluminum shell with anti-glare convex glass and built-in sequential LED turn signals.",
			"Gương Rizoma Veloce L tích hợp đèn xi-nhan LED chạy đuổi và mặt kính chống chói xanh."));
		list.add(gear("gear-034", "Puig Hypernaked Bar-End Billet Mirrors", "Puig", "MIRROR", "BIKE",
			"MT-03, MT-07, MT-09, CB650R, Z900, Duke, Monster", 4600000L, 0.1, 0.0, -0.5, 95, "stock", "#0F172A", "PRO",
			"Low-profile handlebar-end mirrors that clean up the upper cockpit silhouette on naked bikes.",
			"Gương gù tay lái Puig Hypernaked giúp phần ghi-đông xe Naked gọn gàng và hầm hố hơn."));
		list.add(gear("gear-035", "CRG Arrow Anodized Folding Bar-End Mirrors", "CRG", "MIRROR", "BIKE",
			"All Naked, Cafe Racer & Streetfighter Bikes", 5400000L, 0.1, 0.0, -0.5, 95, "stock", "#1E293B", "EPIC",
			"6061-T6 billet aluminum arrow-profile bar-end mirrors with multi-position detent folding.",
			"Gương gù CRG Arrow nhôm nguyên khối 6061-T6 gập đa góc độ cực kỳ sắc nét."));
		list.add(gear("gear-036", "Ducabike CNC Mirror Hole Caps Anodized Gold", "Ducabike", "MIRROR", "BIKE",
			"Ducati, Yamaha, Honda, BMW, Kawasaki", 1450000L, 0.1, 0.0, -0.8, 95, "stock", "#EAB308", "PRO",
			"Precision Italian billet caps to cover mirror threads when running bar-end mirrors or mirrorless track setups.",
			"Ốc bịt chân gương Ducabike nhôm CNC màu vàng Gold khi tháo gương zin."));
		list.add(gear("gear-037", "Evotech Performance Track-Day Mirror Blank Plates", "Evotech", "MIRROR", "BIKE",
			"BMW S1000RR, Yamaha R1/R6/R3, Kawasaki ZX-10R/ZX-6R", 1950000L, 0.2, 0.0, -0.9, 95, "stock", "#0F172A", "PRO",
			"Powder-coated lightweight alloy blanking plates used by British Superbike teams.",
			"Nắp che chân gương Evotech chuẩn giải đua BSB giúp đầu xe liền lạc hoàn toàn."));
		list.add(gear("gear-038", "Gilles Tooling Aero Carbon Mirror Caps", "Gilles Tooling", "MIRROR", "BIKE",
			"BMW Motorrad, Yamaha, KTM", 3200000L, 0.2, 0.0, -0.7, 95, "stock", "#38BDF8", "RARE",
			"Ultra-light carbon/aluminum hybrid mirror delete covers with laser-engraved Gilles branding.",
			"Bộ che chân gương Gilles Tooling phối sợi Carbon siêu nhẹ."));
		list.add(gear("gear-039", "Carbon Fiber M-Performance Wing Mirror Covers", "BMW M Performance", "MIRROR", "CAR",
			"BMW, Ford, Porsche, Subaru, Honda, Toyota", 12500000L, 0.2, 0.0, -0.6, 95, "stock", "#1E293B", "EPIC",
			"Autoclave dry carbon fiber aerodynamic horn-style side mirror housings for cars.",
			"Ốp gương chiếu hậu ô tô sợi Dry Carbon thiết kế tai thỏ M-Performance khí động học."));
		list.add(gear("gear-040", "CraftSquare Touring Competition GT Carbon Mirrors", "CraftSquare", "MIRROR", "CAR",
			"All JDM & Track Cars", 15800000L, 0.5, 0.0, -1.8, 95, "stock", "#0F172A", "LEGENDARY",
			"Super GT time-attack carbon bullet mirrors with blue wide-angle lenses and titanium stems.",
			"Gương đua ô tô CraftSquare Carbon siêu nhỏ gọn chuẩn giải đua Super GT Nhật Bản."));

		// ==================== 4. NUMBER PLATE & TAIL TIDY KITS (8 ITEMS) ====================
		list.add(gear("gear-041", "Full Track-Spec Number Plate & Rear Fender Delete", "WayMate Track Division", "PLATE_HOLDER", "BIKE",
			"All Sport & Naked Bikes", 1500000L, 0.3, 0.0, -1.4, 95, "stock", "#EF4444", "LEGENDARY",
			"Completely removes the rear fender extension, license plate, and bracket for a pure Ride 4 closed-circuit race tail.",
			"Tháo bỏ hoàn toàn dè sau và biển số (chuẩn xe đua trong sân Ride 4), giảm 1.4kg phần đuôi xe."));
		list.add(gear("gear-042", "Evotech Performance CNC Tail Tidy Fender Eliminator", "Evotech", "PLATE_HOLDER", "BIKE",
			"All Bikes (MT-03, S1000RR, R1, CBR650R, ZX-10R, Panigale)", 4200000L, 0.1, 0.0, -0.9, 95, "stock", "#1E293B", "EPIC",
			"Replaces the bulky stock plastic rear fender with a tight CNC-machined black aluminum bracket and micro LED plate light.",
			"Pat biển số đút gầm gọn Evotech CNC thay thế dè nhựa zin cồng kềnh, kèm đèn soi biển LED siêu sáng."));
		list.add(gear("gear-043", "NRC New Rage Cycles Tucked LED Undertail Kit", "New Rage Cycles", "PLATE_HOLDER", "BIKE",
			"Ducati, BMW, Yamaha, Kawasaki, Honda", 4800000L, 0.2, 0.0, -1.1, 95, "stock", "#0F172A", "EPIC",
			"Ultra-bright 1mm polycarbonate LED turn signal bar with tucked under-tail license plate mount.",
			"Bộ đuôi đèn xi-nhan LED liền khối NRC kèm pat biển số giấu gầm cực gọn."));
		list.add(gear("gear-044", "Puig Adjustable Angle Racing License Plate Holder", "Puig", "PLATE_HOLDER", "BIKE",
			"All Sport & Naked Bikes", 3100000L, 0.0, 0.0, -0.8, 95, "stock", "#334155", "PRO",
			"Adjustable inclination bracket with removable turn signal supports and homologated LED light.",
			"Pat biển số Puig tùy chỉnh góc nghiêng linh hoạt, sơn tĩnh điện chống gỉ."));
		list.add(gear("gear-045", "Rizoma Fox Billet Aluminum Tail Tidy", "Rizoma", "PLATE_HOLDER", "BIKE",
			"All Premium Naked & Supersport Bikes", 6500000L, 0.1, 0.0, -0.9, 95, "stock", "#1E293B", "EPIC",
			"Italian billet aluminum tail tidy with integrated SMD LED illumination and quick-release plate frame.",
			"Pat biển số Rizoma Fox nhôm nguyên khối chuẩn Ý với thiết kế sắc sảo."));
		list.add(gear("gear-046", "Yoshimura Fender Eliminator Kit w/ Carbon Frame", "Yoshimura", "PLATE_HOLDER", "BIKE",
			"Suzuki, Yamaha, Honda, Kawasaki", 4500000L, 0.1, 0.0, -0.8, 95, "stock", "#DC2626", "EPIC",
			"Laser-cut stainless bracket with anodized aluminum housing and carbon fiber license frame.",
			"Bộ rút gọn dè sau Yoshimura kèm khung viền biển số sợi Carbon."));
		list.add(gear("gear-047", "Quick-Release Magnetic Track Day Plate Mount", " TST Industries", "PLATE_HOLDER", "ALL",
			"All Bikes & Cars", 2600000L, 0.1, 0.0, -0.5, 95, "stock", "#38BDF8", "RARE",
			"Allows 2-second tool-free removal of the number plate when entering a closed racing circuit or photo shoot.",
			"Giá đỡ biển số nam châm tháo lắp nhanh trong 2 giây khi vào sân đua hoặc chụp ảnh 3D."));
		list.add(gear("gear-048", "GT3 Rear Carbon Diffuser & Front Plate Delete Kit", "Vorsteiner", "PLATE_HOLDER", "CAR",
			"All Cars & Pickup Trucks", 18500000L, 0.8, 0.0, -1.5, 95, "stock", "#1E293B", "LEGENDARY",
			"Removes front bumper license bracket for clean intercooler airflow and adds a rear carbon aero diffuser.",
			"Tháo biển số cản trước tối ưu luồng gió két làm mát và nâng cấp khuếch tán gió gầm sau Carbon."));

		// ==================== 5. TIRES & RACING SLICKS (12 ITEMS) ====================
		list.add(gear("gear-049", "Pirelli Diablo Supercorsa SP V4 Dual-Compound", "Pirelli", "TIRES", "BIKE",
			"All Supersport & Hypernaked Bikes", 13800000L, 0.5, 0.8, -0.8, 95, "stock", "#EF4444", "LEGENDARY",
			"Street-legal WSBK replica tire with FLASH tread pattern and SC3 racing shoulder compound for 52° lean angles.",
			"Lốp siêu mô tô Pirelli Supercorsa V4 vân tia chớp, hợp chất cao su đua giúp ôm cua nghiêng tới 52 độ."));
		list.add(gear("gear-050", "Pirelli Diablo Superbike SC1 Track Slick Set", "Pirelli", "TIRES", "BIKE",
			"Track Bikes (S1000RR, R1, Panigale V4, ZX-10R)", 14900000L, 0.8, 1.2, -1.2, 95, "stock", "#F59E0B", "LEGENDARY",
			"Pure grooveless WorldSBK racing slick with yellow Pirelli sidewall lettering for maximum dry circuit grip.",
			"Lốp trơn Pirelli Superbike SC1 chuyên chạy sân đua chuyên nghiệp với tem chữ vàng nổi bật."));
		list.add(gear("gear-051", "Michelin Power GP2 2CT+ Hypersport Set", "Michelin", "TIRES", "BIKE",
			"All Sport & Naked Bikes (MT-03, R3, CBR650R, S1000RR, Z900)", 11500000L, 0.3, 0.5, -0.6, 95, "stock", "#3B82F6", "EPIC",
			"50/50 road-and-track tire featuring MotoGP carbon-black shoulder compounds and velvet sidewall texture.",
			"Lốp Michelin Power GP2 công nghệ 2CT+ bám đường xuất sắc cả khi đi đèo lẫn chạy track."));
		list.add(gear("gear-052", "Michelin Road 6 GT All-Weather Touring Set", "Michelin", "TIRES", "BIKE",
			"All Touring, Naked & Sport Bikes", 10400000L, 0.0, 0.4, 0.0, 95, "stock", "#2563EB", "PRO",
			"100% silica Water Evergrip sipes delivering 15% more wet mountain-pass grip and long mileage.",
			"Lốp Michelin Road 6 chuyên trị đường đèo mưa ướt và sương mù với rãnh thoát nước thông minh."));
		list.add(gear("gear-053", "Bridgestone Battlax Hypersport S23 Set", "Bridgestone", "TIRES", "BIKE",
			"All Sport & Naked Bikes", 10800000L, 0.3, 0.5, -0.5, 95, "stock", "#DC2626", "EPIC",
			"Next-gen pulse groove technology with edge-grip polymers for aggressive canyon carving.",
			"Lốp Bridgestone Battlax S23 thế hệ mới tăng cường độ bám mép lốp khi ôm cua gắt."));
		list.add(gear("gear-054", "Bridgestone Battlax Racing V02 Soft Slick", "Bridgestone", "TIRES", "BIKE",
			"All 600cc-1000cc Track Bikes", 13900000L, 0.7, 1.0, -1.1, 95, "stock", "#F8FAFC", "LEGENDARY",
			"GP-Belt construction maximizes contact patch pressure under hard braking and corner exit.",
			"Lốp đua Bridgestone V02 đai GP-Belt tối ưu diện tích tiếp xúc mặt đường khi phanh gấp."));
		list.add(gear("gear-055", "Dunlop Sportmax Q5S Track-Day Set", "Dunlop", "TIRES", "BIKE",
			"All Sport & Naked Bikes", 11200000L, 0.3, 0.4, -0.5, 95, "stock", "#EAB308", "EPIC",
			"Carbon R compound heats up rapidly without tire warmers for instant canyon and track confidence.",
			"Lốp Dunlop Q5S làm nóng cực nhanh không cần chăn ủ nhiệt, bám đường tức thì."));
		list.add(gear("gear-056", "Metzeler Racetec RR K3 Endurance Set", "Metzeler", "TIRES", "BIKE",
			"All Sport & Naked Bikes", 11600000L, 0.4, 0.5, -0.6, 95, "stock", "#0284C7", "EPIC",
			"Isle of Man TT winning road-racing tire engineered for high-speed stability over bumpy tarmac.",
			"Lốp vô địch giải đua đường phố Isle of Man TT, cực kỳ ổn định ở tốc độ cao."));
		list.add(gear("gear-057", "Pirelli Scorpion Rally STR Dual-Sport ADV Set", "Pirelli", "TIRES", "BIKE",
			"CB500X, R1250GS, Africa Twin, Tenere 700, Scrambler", 9800000L, 0.0, 0.6, 0.2, 95, "stock", "#D97706", "PRO",
			"Knobby adventure block tread with high-silica street stability for Ha Giang gravel & asphalt loops.",
			"Lốp gai địa hình hỗn hợp Pirelli Scorpion Rally STR hoàn hảo để chinh phục Hà Giang."));
		list.add(gear("gear-058", "Michelin Pilot Sport Cup 2 R Track Set", "Michelin", "TIRES", "CAR",
			"All Performance Cars", 48000000L, 1.5, 2.5, -2.0, 95, "stock", "#3B82F6", "LEGENDARY",
			"Nürburgring lap-record semi-slick car tire with velvet motorsport sidewall.",
			"Bộ 4 lốp ô tô bán trơn Michelin Pilot Sport Cup 2 R giữ kỷ lục đường đua Nürburgring."));
		list.add(gear("gear-059", "Toyo Proxes R888R DOT Competition Set", "Toyo Tires", "TIRES", "CAR",
			"All JDM, Euro & Muscle Cars", 36000000L, 1.2, 2.0, -1.4, 95, "stock", "#EF4444", "EPIC",
			"Massive outer tread blocks and wide center rib for explosive launch traction and lateral G-force.",
			"Bộ lốp đua đường phố Toyo R888R gai lớn giúp đề-pa không trượt bánh."));
		list.add(gear("gear-060", "BFGoodrich All-Terrain T/A KO2 Off-Road 4x4 Set", "BFGoodrich", "TIRES", "CAR",
			"Ford Ranger Wildtrak/Raptor, SUVs & 4x4 Trucks", 32000000L, 0.0, 3.0, 4.0, 96, "stock", "#F8FAFC", "EPIC",
			"CoreGard serrated shoulder lugs and raised white lettering for extreme mud, rock, and overland trails.",
			"Bộ lốp địa hình BFGoodrich KO2 chữ trắng nổi bật, gai vai chống cắt chém cho bán tải 4x4."));

		// ==================== 6. BRAKES & MASTER CYLINDERS (10 ITEMS) ====================
		list.add(gear("gear-061", "Brembo Stylema R Monoblock Front Calipers (Pair)", "Brembo", "BRAKES", "BIKE",
			"All Sport & Naked Bikes", 24500000L, 0.0, 0.0, -0.7, 95, "stock", "#EF4444", "LEGENDARY",
			"Ultralight cast monoblock calipers with airflow cooling ducts around the titanium pistons.",
			"Cặp heo dầu trước Brembo Stylema R nguyên khối có khe tản nhiệt gió quanh piston."));
		list.add(gear("gear-062", "Brembo GP4-RX CNC Nickel-Plated MotoGP Calipers", "Brembo", "BRAKES", "BIKE",
			"All Supersport & Hypernaked Bikes", 42000000L, 0.0, 0.0, -0.9, 95, "stock", "#E2E8F0", "LEGENDARY",
			"Machined from solid billet aluminum with mirror-like nickel coating and pad-sliding guides.",
			"Heo dầu Brembo GP4-RX tiện CNC nguyên khối mạ Niken sáng bóng chuẩn MotoGP."));
		list.add(gear("gear-063", "Brembo 19RCS Corsa Corta Radial Master Cylinder", "Brembo", "BRAKES", "BIKE",
			"All Bikes", 9800000L, 0.0, 0.0, -0.2, 95, "stock", "#1E293B", "EPIC",
			"3-mode bite-point selector (Normal, Sport, Race) inherited directly from MotoGP braking systems.",
			"Cùm phanh chính Brembo 19RCS Corsa Corta chỉnh 3 chế độ ăn phanh Normal / Sport / Race."));
		list.add(gear("gear-064", "Brembo T-Drive 320mm Floating Racing Discs", "Brembo", "BRAKES", "BIKE",
			"All 600cc-1000cc Bikes", 16800000L, 0.2, 0.0, -0.6, 95, "stock", "#EAB308", "EPIC",
			"T-shaped guillotine pins between rotor blade and CNC bell transmit higher braking torque without warping.",
			"Cặp đĩa phanh nổi Brembo T-Drive 320mm truyền lực phanh cực đại chống cong vênh ở nhiệt độ cao."));
		list.add(gear("gear-065", "Galespeed Elaborate VRC Billet Master Cylinder", "Galespeed", "BRAKES", "BIKE",
			"All Bikes", 14200000L, 0.0, 0.0, -0.3, 95, "stock", "#38BDF8", "EPIC",
			"Japanese forged & CNC-machined radial pump with variable lever ratio adjustment.",
			"Cùm phanh Galespeed Elaborate VRC rèn nguyên khối kết hợp tiện CNC siêu mượt từ Nhật Bản."));
		list.add(gear("gear-066", "Braking Wave WK Floating Front & Rear Rotors", "Braking", "BRAKES", "BIKE",
			"All Bikes (MT-03, R3, CBR650R, ZX-6R, S1000RR)", 11500000L, 0.1, 0.0, -0.5, 95, "stock", "#94A3B8", "PRO",
			"Petal-wave outer contour sheds mud/water faster and reduces unsprung rotational inertia.",
			"Bộ đĩa phanh lượn sóng Braking Wave giúp tản nhiệt nhanh và giảm trọng lượng quay."));
		list.add(gear("gear-067", "Hel Performance Carbon-Braided Stainless Brake Lines", "Hel Performance", "BRAKES", "ALL",
			"All Bikes & Cars", 4500000L, 0.0, 0.0, -0.2, 95, "stock", "#EF4444", "PRO",
			"PTFE-lined stainless braided hoses eliminate spongy lever feel under hard downhill pass braking.",
			"Bộ dây dầu bấm đầu inox Hel Performance chống nở ống khi đổ đèo liên tục."));
		list.add(gear("gear-068", "EBC GPFAX Sintered Track-Day Brake Pads", "EBC Brakes", "BRAKES", "BIKE",
			"All Bikes", 3200000L, 0.0, 0.0, 0.0, 95, "stock", "#F59E0B", "PRO",
			"Ultra-high friction coefficient (0.7) sintered copper alloy pads for fade-free stopping power.",
			"Bố thắng kim loại nung chảy EBC GPFAX ma sát cực cao, không bị mất phanh khi nóng."));
		list.add(gear("gear-069", "Brembo GT-R 6-Piston Carbon-Ceramic Car Big Brake Kit", "Brembo", "BRAKES", "CAR",
			"All Cars & Performance Trucks", 145000000L, 0.0, 0.0, -8.5, 95, "stock", "#EF4444", "LEGENDARY",
			"380mm cross-drilled carbon-ceramic rotors with 6-pot monoblock calipers in Rosso Red.",
			"Bộ phanh lớn ô tô Brembo GT-R 6 piston kèm đĩa gốm Carbon-Ceramic 380mm siêu nhẹ."));
		list.add(gear("gear-070", "Endless Mono6 Racing Anodized Blue Brake System", "Endless", "BRAKES", "CAR",
			"All JDM & Euro Cars", 112000000L, 0.0, 0.0, -6.2, 95, "stock", "#2563EB", "LEGENDARY",
			"Forged Japanese endurance racing 6-pot caliper kit in signature Endless blue.",
			"Hệ thống phanh đua ô tô Endless Mono6 màu xanh dương đặc trưng từ Nhật Bản."));

		// ==================== 7. SUSPENSION & STEERING DAMPERS (10 ITEMS) ====================
		list.add(gear("gear-071", "Öhlins FGRT 200 NIX30 Gold Upside-Down Front Forks", "Öhlins", "SUSPENSION", "BIKE",
			"All Supersport & Hypernaked Bikes", 68000000L, 0.0, 0.0, -0.8, 95, "stock", "#EAB308", "LEGENDARY",
			"Iconic Swedish gold-anodized forks with separate compression (left leg) and rebound (right leg) NIX30 damping.",
			"Cặp phuộc trước hành trình ngược Öhlins FGRT 200 NIX30 vàng óng chuẩn siêu mô tô."));
		list.add(gear("gear-072", "Öhlins TTX GP Pro Twin-Tube Rear Shock", "Öhlins", "SUSPENSION", "BIKE",
			"All Bikes (MT-03, R3, CBR650R, MT-09, R1, S1000RR, ZX-10R)", 36500000L, 0.0, 0.0, -0.6, 95, "stock", "#EAB308", "LEGENDARY",
			"MotoGP-derived twin-tube cavitation-free shock with tool-free high/low speed compression dials.",
			"Phuộc bình dầu sau Öhlins TTX GP công nghệ ống đôi chống sủi bọt khí chuẩn MotoGP."));
		list.add(gear("gear-073", "Öhlins SD 008 Blackline Scotts Steering Damper", "Öhlins", "SUSPENSION", "BIKE",
			"All Bikes", 12500000L, 0.0, 0.0, 0.2, 95, "stock", "#1E293B", "EPIC",
			"18-click adjustable pressurized steering damper that eliminates high-speed tank-slappers over bumps.",
			"Trợ lực cổ Öhlins Blackline 18 nấc chỉnh giúp chống sàng lắc đầu xe ở tốc độ cao."));
		list.add(gear("gear-074", "Bitubo ECH29 Pressurized Nitrogen Fork Cartridges", "Bitubo", "SUSPENSION", "BIKE",
			"All Sport & Naked Bikes", 34000000L, 0.0, 0.0, -0.5, 95, "stock", "#EF4444", "EPIC",
			"Italian WorldSSP pressurized front fork internals with hydraulic bottom-out control.",
			"Bộ ruột phuộc trước nén khí Nitơ Bitubo ECH29 giúp đầu xe đầm chắc khi phanh gấp vào cua."));
		list.add(gear("gear-075", "K-Tech DDS Pro Direct Damping System Rear Shock", "K-Tech", "SUSPENSION", "BIKE",
			"All Sport & Naked Bikes", 35000000L, 0.0, 0.0, -0.5, 95, "stock", "#F97316", "EPIC",
			"Isle of Man TT proven rear suspension with hydraulic spring preload adjuster.",
			"Phuộc sau K-Tech DDS Pro danh tiếng tại giải đua Isle of Man TT."));
		list.add(gear("gear-076", "Hyperpro RSC Speed-Sensitive Steering Damper", "Hyperpro", "SUSPENSION", "BIKE",
			"All Bikes", 9800000L, 0.0, 0.0, 0.2, 95, "stock", "#7C3AED", "PRO",
			"Reactive Safety Control valve stays light at parking speeds and stiffens automatically during sudden wobbles.",
			"Trợ lực cổ thông minh Hyperpro RSC nhẹ nhàng khi đi chậm và tự siết cứng khi gặp ổ gà."));
		list.add(gear("gear-077", "Matris F25R Hydraulic Fork Cartridge Kit", "Matris", "SUSPENSION", "BIKE",
			"MT-03, R3, CB650R, CBR650R, Ninja 400/650, Monster", 24500000L, 0.0, 0.0, -0.4, 95, "stock", "#F59E0B", "EPIC",
			"Transforms non-adjustable stock forks into fully adjustable racing suspension.",
			"Nâng cấp phuộc zin thành phuộc đua chỉnh full thông số với bộ Cartridge Matris F25R."));
		list.add(gear("gear-078", "WP Apex Pro 7548 Close-Cartridge Superbike Forks", "WP Suspension", "SUSPENSION", "BIKE",
			"KTM, Husqvarna, BMW, Yamaha", 62000000L, 0.0, 0.0, -0.7, 95, "stock", "#F97316", "LEGENDARY",
			"Cone-valve technology provides limitless damping progression without harshness.",
			"Phuộc trước WP Apex Pro 7548 công nghệ van nón Cone-Valve siêu nhạy."));
		list.add(gear("gear-079", "KW Variant 3 Inox-Line Adjustable Coilover Kit", "KW Suspensions", "SUSPENSION", "CAR",
			"All Performance Cars", 68000000L, 0.0, 0.0, -4.5, 95, "stock", "#EAB308", "LEGENDARY",
			"Independent rebound and compression damping with stainless steel struts for corner-weight perfection.",
			"Bộ phuộc ô tô KW V3 chỉnh độc lập độ nén và độ hồi, hạ trọng tâm xe hoàn hảo."));
		list.add(gear("gear-080", "Fox 2.5 Factory Race Series Internal Bypass Shocks", "Fox Racing Shox", "SUSPENSION", "CAR",
			"Ford Ranger Wildtrak/Raptor, 4x4 Pickups & SUVs", 74000000L, 0.0, 0.0, 1.5, 95, "stock", "#F97316", "LEGENDARY",
			"Position-sensitive desert racing shock absorbers with DSC external reservoirs for high-speed off-road jumps.",
			"Bộ phuộc bình dầu rời Fox 2.5 Factory Race chuyên trị địa hình cát và bay nhảy off-road cho bán tải."));

		// ==================== 8. FORGED & CARBON WHEELS (10 ITEMS) ====================
		list.add(gear("gear-081", "Marchesini M10RS Kompe Forged Magnesium Gold Wheels", "Marchesini", "WHEELS", "BIKE",
			"All Sport & Naked Bikes", 78000000L, 1.2, 1.5, -3.8, 95, "stock", "#D4AF37", "LEGENDARY",
			"10-spoke multi-directional forged magnesium rims in anodized racing gold. Cuts gyroscopic inertia by 32%.",
			"Cặp mâm Marchesini M10RS hợp kim Magie rèn 10 chấu màu Vàng Gold, giảm 3.8kg giúp lật cua siêu nhanh."));
		list.add(gear("gear-082", "BST Rapid Tek 5-Split-Spoke Carbon Fiber Wheels", "BST Carbon", "WHEELS", "BIKE",
			"All Supersport & Hypernaked Bikes", 96000000L, 1.8, 2.2, -4.6, 95, "stock", "#1E293B", "LEGENDARY",
			"Single-piece hollow carbon fiber monocoque wheels for breathtaking acceleration and flickability.",
			"Cặp mâm sợi Carbon nguyên khối BST Rapid Tek siêu nhẹ (-4.6kg), tăng tốc và vào cua nhạy bén tức thì."));
		list.add(gear("gear-083", "Rotobox Bullet Convex Carbon Fiber Wheel Set", "Rotobox", "WHEELS", "BIKE",
			"All Sport & Naked Bikes", 92000000L, 1.7, 2.0, -4.4, 95, "stock", "#0F172A", "LEGENDARY",
			"Ultra-thin 3-component carbon composite spokes with forged 7075-T6 aluminum hubs.",
			"Mâm Carbon đúc áp lực cao Rotobox Bullet với nan mảnh sắc lẹm và đùm nhôm 7075-T6."));
		list.add(gear("gear-084", "OZ Racing Piega R Forged Aluminum Anodized Blue", "OZ Racing", "WHEELS", "BIKE",
			"All Bikes", 58000000L, 1.0, 1.2, -3.1, 95, "stock", "#2563EB", "EPIC",
			"5-spoke C-channel forged aluminum racing wheel set finished in electric factory blue.",
			"Cặp mâm nhôm nén OZ Racing Piega R 5 chấu chữ Y màu xanh GP tuyệt đẹp."));
		list.add(gear("gear-085", "BMW M Performance Carbon Wheel Set w/ M Stripe", "BMW M Performance", "WHEELS", "BIKE",
			"BMW S1000RR, S1000R, M1000RR, M1000R", 89000000L, 1.6, 1.9, -4.2, 95, "stock", "#0066B1", "LEGENDARY",
			"High-gloss clear-coated braided carbon rims with factory M Motorsport tri-color rim tape.",
			"Cặp mâm Carbon chính hãng BMW M Performance kèm viền chỉ 3 màu M Motorsport."));
		list.add(gear("gear-086", "ThyssenKrupp Style 1 Braided Carbon Fiber Rims", "ThyssenKrupp", "WHEELS", "BIKE",
			"BMW, Ducati, Yamaha, Kawasaki, Honda", 86000000L, 1.5, 1.8, -4.1, 95, "stock", "#334155", "LEGENDARY",
			"Seamless radial-braided carbon fiber wheels engineered on the world's largest carbon braiding loom.",
			"Mâm sợi Carbon đan liền mạch không mối nối ThyssenKrupp từ Đức."));
		list.add(gear("gear-087", "Galespeed Type-GP1S Forged Racing White Wheels", "Galespeed", "WHEELS", "BIKE",
			"MT-03, R3, Ninja 400, CBR650R, ZX-6R, R1", 49000000L, 0.9, 1.1, -2.9, 95, "stock", "#F8FAFC", "EPIC",
			"8000-ton forged A6061 aluminum 5-spoke wheels in championship gloss white.",
			"Mâm nhôm rèn áp lực 8000 tấn Galespeed Type-GP1S màu Trắng Đua thanh lịch."));
		list.add(gear("gear-088", "BBS FI-R Forged Duralumin Pocketed Spokes (Set of 4)", "BBS", "WHEELS", "CAR",
			"All Performance Cars", 185000000L, 3.2, 4.5, -14.0, 95, "stock", "#D4AF37", "LEGENDARY",
			"Iconic German forged wheels with weight-saving milled cutouts through each Y-spoke.",
			"Bộ 4 mâm ô tô BBS FI-R rèn hợp kim siêu nhẹ với các khe khoét giảm trọng lượng trên từng nan mâm."));
		list.add(gear("gear-089", "Rays Volk Racing TE37 Saga S-Plus Bronze (Set of 4)", "Rays Engineering", "WHEELS", "CAR",
			"All Cars & Pickups", 96000000L, 2.5, 3.5, -10.5, 95, "stock", "#B45309", "LEGENDARY",
			"The undisputed 6-spoke forged monoblock JDM icon in anodized Blast Bronze.",
			"Huyền thoại mâm 6 chấu Rays Volk Racing TE37 màu Đồng Bronze rèn nguyên khối từ Nhật Bản."));
		list.add(gear("gear-090", "Method Race Wheels 305 NV Matte Black Beadlock 4x4", "Method Race", "WHEELS", "CAR",
			"Ford Ranger Wildtrak/Raptor, 4x4 Trucks & SUVs", 54000000L, 0.0, 1.5, -2.0, 95, "stock", "#1E293B", "EPIC",
			"Heavy-duty off-road beadlock ring wheels with gold zinc bolts for low-PSI rock & sand crawling.",
			"Bộ mâm off-road Method 305 NV viền ốc vàng chống tuột lốp khi xả hơi đi cát và leo đá."));

		// ==================== 9. WINDSHIELD & CARBON AERO WINGLETS (8 ITEMS) ====================
		list.add(gear("gear-091", "Puig R-Racer Double Bubble Dark Smoke Windshield", "Puig", "WINDSHIELD", "BIKE",
			"All Fairing & Naked Bikes", 3200000L, 0.5, 0.0, -0.2, 95, "stock", "#0F172A", "PRO",
			"Wind-tunnel tested taller double-bubble profile deflects helmet buffeting at 250+ km/h.",
			"Kính chắn gió Puig R-Racer đen khói 2 tầng giúp núp gió hoàn hảo ở tốc độ cao."));
		list.add(gear("gear-092", "Zero Gravity Corsa Clear WSBK Track Windscreen", "Zero Gravity", "WINDSHIELD", "BIKE",
			"All Supersport Bikes", 2950000L, 0.4, 0.0, -0.2, 95, "stock", "#E2E8F0", "PRO",
			"Optically distortion-free acrylic race bubble designed for full tank-tuck visibility.",
			"Kính gió trong suốt Zero Gravity Corsa chuẩn WSBK không biến dạng hình ảnh khi núp gió quay video."));
		list.add(gear("gear-093", "WRS WSBK High-Screen Iridium Blue Rainbow", "WRS", "WINDSHIELD", "BIKE",
			"All Sport Bikes", 3800000L, 0.4, 0.0, -0.2, 95, "stock", "#38BDF8", "EPIC",
			"Reflective iridium blue-violet race screen used by MotoGP & WorldSBK riders.",
			"Kính chắn gió WRS tráng gương Iridium xanh tím đổi màu cực ngầu."));
		list.add(gear("gear-094", "MotoGP Bi-Plane Carbon Fiber Downforce Winglets", "Ilmberger Carbon", "BODY_AERO", "BIKE",
			"All Sport & Naked Bikes", 14500000L, 0.8, 0.0, -0.3, 95, "stock", "#1E293B", "LEGENDARY",
			"Autoclave carbon side winglets generating +16.3kg of anti-wheelie front downforce at high speed.",
			"Cặp cánh gió Carbon 2 tầng chuẩn MotoGP tạo lực ép 16.3kg chống bốc đầu khi thốc ga."));
		list.add(gear("gear-095", "Ilmberger Full Twill Carbon Fiber Racing Belly Pan", "Ilmberger Carbon", "BODY_AERO", "BIKE",
			"All Bikes", 16800000L, 0.6, 0.0, -1.2, 95, "stock", "#0F172A", "EPIC",
			"Extended lower fairing carbon belly pan that channels cooling air over the exhaust headers.",
			"Ốp mỏ cày sợi Carbon Ilmberger kéo dài che kín cổ pô và tối ưu khí động học gầm xe."));
		list.add(gear("gear-096", "Puig Downforce Naked Frontal Chin Spoiler", "Puig", "BODY_AERO", "BIKE",
			"MT-03, MT-07, MT-09, CB650R, Z900, Duke", 4900000L, 0.4, 0.0, -0.1, 95, "stock", "#1E293B", "PRO",
			"Front headlight-underneath aero winglet specifically sculpted for naked streetfighters.",
			"Cánh gió mũi xe Puig Downforce gắn dưới cụm đèn pha cho dòng xe Naked Bike."));
		list.add(gear("gear-097", "APR Performance GT-250 Swan-Neck Carbon Rear Wing", "APR Performance", "BODY_AERO", "CAR",
			"All Sport Cars & Pickups", 46000000L, 1.2, 0.0, 2.5, 95, "stock", "#1E293B", "LEGENDARY",
			" computational fluid dynamics (CFD) 67-inch carbon fiber airfoil for massive rear-axle cornering grip.",
			"Cánh gió đuôi ô tô sợi Carbon APR GT-250 chân thiên nga tạo lực ép đuôi xe cực lớn."));
		list.add(gear("gear-098", "Vorsteiner Aero Dry Carbon Front Splitter & Hood Vent", "Vorsteiner", "BODY_AERO", "CAR",
			"All Cars & Performance Trucks", 52000000L, 1.5, 0.0, -5.8, 95, "stock", "#0F172A", "LEGENDARY",
			"Vented dry-carbon hood and aggressive front lip splitter reducing front-end lift and engine bay heat.",
			"Combo nắp capo Carbon có khe thoát nhiệt và líp cản trước Vorsteiner siêu nhẹ."));

		// ==================== 10. ECU, FILTER, QUICKSHIFTER & LIGHTING (7 ITEMS) ====================
		list.add(gear("gear-099", "Sprint Filter P08 F1-85 Waterproof Racing Air Filter", "Sprint Filter", "ECU_FILTER", "ALL",
			"All Bikes & Cars", 4800000L, 2.8, 2.1, -0.2, 96, "stock", "#F97316", "EPIC",
			"Single-layer 85-micron polyester mesh delivering 3x higher airflow than cotton gauze filters.",
			"Lọc gió đua chống nước Sprint Filter P08 F1-85 cho lưu lượng gió nạp gấp 3 lần lọc zin."));
		list.add(gear("gear-100", "DNA Stage 2 High-Flow Air Box Cover & Filter Kit", "DNA Filters", "ECU_FILTER", "BIKE",
			"All Bikes", 5600000L, 3.5, 2.9, -0.3, 97, "stock", "#EF4444", "EPIC",
			"Opens up intake induction roar and adds midrange torque when paired with an aftermarket exhaust.",
			"Bộ lọc gió DNA Stage 2 tăng âm thanh hút gió đầy phấn khích và mở tua máy mượt mà."));
		list.add(gear("gear-101", "Woolich Racing ECU Flash + Pit Limiter + Launch Control", "Woolich Racing", "ECU_FILTER", "BIKE",
			"All Fuel-Injected Bikes", 11500000L, 6.5, 5.4, 0.0, 98, "stock", "#38BDF8", "LEGENDARY",
			"Custom fuel/ignition maps, removes top-speed governor, raises rev limit +600 RPM, and enables decel pops.",
			"Map ECU Woolich Racing mở giới hạn vòng tua máy, tối ưu xăng lửa theo pô độ và bật tính năng Launch Control."));
		list.add(gear("gear-102", "Dynojet Power Commander V + Wideband AutoTune", "Dynojet", "ECU_FILTER", "BIKE",
			"All Bikes", 12800000L, 5.2, 4.6, 0.2, 96, "stock", "#EF4444", "EPIC",
			"Real-time closed-loop air/fuel ratio self-tuning module for peak horsepower at any altitude.",
			"Bộ tinh chỉnh xăng lửa tự động Dynojet Power Commander V + AutoTune theo độ cao đèo núi."));
		list.add(gear("gear-103", "Translogic IntelliShift Bi-Directional Quickshifter & Blipper", "Translogic", "ECU_FILTER", "BIKE",
			"All Bikes", 13500000L, 1.0, 0.5, 0.1, 96, "stock", "#22C55E", "LEGENDARY",
			"Seamless clutchless upshifts and auto-blip downshifts with adaptive MotoGP strain-gauge sensor.",
			"Sang số nhanh 2 chiều Quickshifter & Auto-Blipper không cần bóp côn chuẩn xe đua."));
		list.add(gear("gear-104", "Baja Designs LP6 Pro Amber/White ADV Auxiliary LED Pod", "Baja Designs", "LIGHTING", "ALL",
			"All ADV Bikes, Naked Bikes & 4x4 Trucks", 14900000L, 0.0, 0.0, 0.8, 95, "stock", "#F59E0B", "EPIC",
			"11,225-lumen forward-projecting fog and mountain pass laser/LED pods with amber DRL halo.",
			"Cặp đèn trợ sáng phá sương Baja Designs LP6 Pro 11.225 lumen ánh sáng vàng/trắng chinh phục đèo đêm."));
		list.add(gear("gear-105", "Cyberpunk RGB Underglow & Demon Eye Halo LED Kit", "WayMate Custom Lighting", "LIGHTING", "ALL",
			"All Bikes & Cars", 3900000L, 0.0, 0.0, 0.3, 95, "stock", "#06B6D4", "EPIC",
			"App-controlled waterproof neon chassis underglow and red/cyan headlight demon-eye projection.",
			"Hệ thống đèn LED gầm Cyberpunk đổi màu RGB và mắt quỷ pha trước làm nổi bật xe trong đêm."));

		// ==================== PARTS FOR CRUISERS, SCOOTERS, MOTOCROSS, TWO-STROKES, SUPERCARS AND TUNER CARS ====================
		list.add(gear("gear-106", "Vance & Hines Shortshots Staggered Black", "Vance & Hines", "EXHAUST", "BIKE",
			"Harley-Davidson & Cruisers", 18500000L, 4.5, 6.2, -5.1, 112, "vance_hines", "#1F2937", "LEGENDARY",
			"Two staggered slash-cut pipes with almost no silencer: every stroke of the V-twin hits like a drum.",
			"Cặp pô ngắn cắt vát so le, gần như không tiêu âm: từng nhịp máy V-twin nện như trống."));
		list.add(gear("gear-107", "Vance & Hines Big Radius 2-into-2 Chrome", "Vance & Hines", "EXHAUST", "BIKE",
			"Harley-Davidson & Cruisers", 24900000L, 5.0, 7.0, -3.8, 109, "vance_hines", "#E5E7EB", "LEGENDARY",
			"Wide chrome pipes that sweep around the engine for a deep, round rumble.",
			"Cặp ống chrome lớn ôm vòng quanh máy, tiếng trầm tròn và dày."));
		list.add(gear("gear-108", "LeoVince LV-10 Black Edition Slip-On", "LeoVince", "EXHAUST", "BIKE",
			"All Bikes", 8900000L, 2.6, 2.1, -2.6, 107, "leovince", "#111827", "EPIC",
			"Very short steel can with a wire mesh outlet: raw and sharp.",
			"Lon pô thép siêu ngắn, miệng lưới kim loại, tiếng gắt và thô."));
		list.add(gear("gear-109", "Malossi RX Black Scooter Exhaust", "Malossi", "EXHAUST", "BIKE",
			"Scooters & Underbone Bikes", 7900000L, 1.8, 1.6, -1.4, 99, "leovince", "#DC2626", "EPIC",
			"Italian racing exhaust for scooters with a red end cap.",
			"Pô đua Ý cho xe tay ga và xe số, chụp đuôi đỏ đặc trưng."));
		list.add(gear("gear-110", "FMF Factory 4.1 RCT Titanium", "FMF Racing", "EXHAUST", "BIKE",
			"Motocross & Enduro", 22900000L, 3.2, 2.8, -1.3, 110, "fmf", "#2563EB", "LEGENDARY",
			"Titanium motocross silencer that lets a big single bark.",
			"Pô titan dân cào cào, giúp máy một xi-lanh sủa đanh và vọt."));
		list.add(gear("gear-111", "Pro Circuit Ti-6 Pro Titanium System", "Pro Circuit", "EXHAUST", "BIKE",
			"Motocross & Enduro", 26500000L, 3.6, 3.0, -1.6, 111, "fmf", "#EF4444", "LEGENDARY",
			"Works-style titanium system with a carbon end cap from the supercross paddock.",
			"Full pô titan chụp carbon theo kiểu xe đua supercross."));
		list.add(gear("gear-112", "HP Corse Evoxtreme 310 Black", "HP Corse", "EXHAUST", "BIKE",
			"All Bikes", 15900000L, 3.4, 2.9, -2.4, 108, "hp_corse", "#111827", "EPIC",
			"Aggressive Italian oval can with a slanted cut outlet.",
			"Pô Ý thân oval đen, miệng cắt vát dữ dằn."));
		list.add(gear("gear-113", "Racefit Growler Blue Titanium", "Racefit", "EXHAUST", "BIKE",
			"All Bikes", 24500000L, 4.2, 3.6, -3.2, 113, "racefit", "#1D4ED8", "LEGENDARY",
			"Hand-made British titanium with a huge open mouth. The name says it all.",
			"Pô titan xanh làm tay tại Anh, miệng loe lớn, gầm đúng như tên gọi."));
		list.add(gear("gear-114", "MIVV Delta Race Carbon Cap", "MIVV", "EXHAUST", "BIKE",
			"All Bikes", 12900000L, 3.0, 2.5, -2.2, 106, "mivv", "#1F2937", "EPIC",
			"Black steel body with a faceted carbon end cap.",
			"Thân thép đen, chụp đuôi carbon nhiều cạnh."));
		list.add(gear("gear-115", "Remus Hypercone Titanium", "Remus", "EXHAUST", "BIKE",
			"All Bikes", 16900000L, 3.1, 2.7, -2.5, 104, "mivv", "#A8A29E", "EPIC",
			"Austrian cone with a carbon outlet: full mids, calm at cruising speed.",
			"Pô côn của Áo, miệng carbon, tiếng đầy ở dải giữa và êm khi đi đều."));
		list.add(gear("gear-116", "Zard Conical Steel Racing", "Zard", "EXHAUST", "BIKE",
			"All Bikes", 14900000L, 2.9, 2.8, -2.1, 108, "zard", "#D1D5DB", "EPIC",
			"Long brushed cone for a fat, old-school voice.",
			"Pô côn dài thép xước, giọng dày kiểu cổ điển."));
		list.add(gear("gear-117", "SC-Project GP70-R Titanium", "SC-Project", "EXHAUST", "BIKE",
			"All Superbikes & Naked Bikes", 23900000L, 4.6, 3.9, -3.5, 114, "sc_project_crt", "#DC2626", "LEGENDARY",
			"Tiny MotoGP-style can with a titanium mesh. Not for quiet streets.",
			"Lon pô ngắn kiểu MotoGP, lưới titan, không dành cho phố yên tĩnh."));
		list.add(gear("gear-118", "Jolly Moto Two-Stroke Expansion Chamber", "Jolly Moto", "EXHAUST", "BIKE",
			"Two-Stroke Bikes (RX115, Vespa Classic)", 6900000L, 4.8, 2.2, -1.8, 110, "two_stroke_chamber", "#A855F7", "LEGENDARY",
			"Hand-welded chamber: the engine wakes up in the power band with that ringing scream.",
			"Pô bầu 2 thì hàn tay: vào dải tua là máy bốc lên cùng tiếng rít vang đặc trưng."));
		list.add(gear("gear-119", "Toce T-Slash Razor Tip Red", "Toce", "EXHAUST", "BIKE",
			"All Sport & Naked Bikes", 13900000L, 3.3, 2.6, -2.3, 112, "twobrothers_s1r", "#DC2626", "EPIC",
			"American slash-cut can with a red razor tip.",
			"Pô Mỹ cắt vát, đầu dao cạo màu đỏ."));
		list.add(gear("gear-120", "Capristo Valved Exhaust Chrome Quad Tips", "Capristo", "EXHAUST", "CAR",
			"Supercars (Ferrari, McLaren, Corvette, Porsche, NSX)", 168000000L, 18.0, 16.0, -14.0, 112, "capristo", "#E5E7EB", "LEGENDARY",
			"Valves open and a flat-plane V8 sings like an opera tenor.",
			"Mở van là V8 trục phẳng hát như ca sĩ opera."));
		list.add(gear("gear-121", "iPE Innotech Titanium Valvetronic", "iPE", "EXHAUST", "CAR",
			"Supercars & Tuner Cars", 145000000L, 15.0, 14.0, -16.0, 113, "armytrix", "#D6D3D1", "LEGENDARY",
			"Thin titanium walls for a high, clean Formula-style howl.",
			"Ống titan mỏng cho tiếng hú cao và trong kiểu xe công thức."));
		list.add(gear("gear-122", "Armytrix Valvetronic Carbon Quad", "Armytrix", "EXHAUST", "CAR",
			"All Cars", 98000000L, 14.0, 18.0, -9.0, 112, "armytrix", "#1F2937", "LEGENDARY",
			"Remote-controlled valves, carbon tips and crackles on the way down.",
			"Van điều khiển từ xa, đầu ống carbon, nổ lách tách khi nhả ga."));
		list.add(gear("gear-123", "Milltek Sport Cat-Back Cerakote Black", "Milltek Sport", "EXHAUST", "CAR",
			"All Cars", 46000000L, 9.0, 12.0, -7.0, 106, "borla_atak", "#111827", "EPIC",
			"British cat-back system: deeper everywhere, no drone on the highway.",
			"Hệ thống cat-back của Anh: trầm hơn ở mọi dải tua, không ù khi chạy cao tốc."));
		list.add(gear("gear-124", "Tomei Expreme Ti Full Titanium Cat-Back", "Tomei", "EXHAUST", "CAR",
			"Tuner Cars (Skyline, RX-7, NSX, Civic Type R)", 62000000L, 16.0, 17.0, -12.0, 115, "tomei_ti", "#3B82F6", "LEGENDARY",
			"Single straight titanium pipe from Japan. Loud, metallic and very fast to rev.",
			"Ống titan thẳng một đường từ Nhật: to, vang kim loại, lên tua cực nhanh."));
		list.add(gear("gear-125", "Mugen Twin Loop Titanium", "Mugen", "EXHAUST", "CAR",
			"Tuner Cars (Civic Type R, NSX)", 58000000L, 10.0, 9.0, -8.0, 107, "mugen", "#D6D3D1", "EPIC",
			"The Honda tuner classic: civil below, furious once VTEC opens.",
			"Huyền thoại của dân chơi Honda: hiền ở tua thấp, điên lên khi VTEC mở."));
		list.add(gear("gear-126", "Gulf Racing Heritage Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 14900000L, 0.0, 0.0, 0.0, 95, "stock", "#8FC3E0", "LEGENDARY",
			"Powder blue and orange, as on the Le Mans winners.",
			"Xanh nhạt và cam như dàn xe vô địch Le Mans."));
		list.add(gear("gear-127", "Repsol MotoGP Replica Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 13900000L, 0.0, 0.0, 0.0, 95, "stock", "#F26A00", "LEGENDARY",
			"Orange, red and navy from the MotoGP grid.",
			"Cam, đỏ và xanh navy từ vạch xuất phát MotoGP."));
		list.add(gear("gear-128", "Martini Racing Stripes Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 14900000L, 0.0, 0.0, 0.0, 95, "stock", "#C4101A", "LEGENDARY",
			"White with blue and red stripes from the golden age of rallying.",
			"Nền trắng, sọc xanh đỏ thời hoàng kim của đường đua rally."));
		list.add(gear("gear-129", "Yellow Speedblock Retro Livery", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 9900000L, 0.0, 0.0, 0.0, 95, "stock", "#F2C313", "EPIC",
			"Black speed blocks on yellow, straight from the seventies.",
			"Khối đen trên nền vàng, đúng chất xe đua thập niên 70."));
		list.add(gear("gear-130", "Urban Camo Matte Wrap", "WayMate Paint Lab", "COLOR_WRAP", "ALL",
			"All Bikes & Cars", 8900000L, 0.0, 0.0, 0.1, 95, "stock", "#5C6269", "EPIC",
			"Grey city camouflage with a matte finish.",
			"Rằn ri xám đô thị, bề mặt nhám."));
		list.add(gear("gear-131", "Motogadget m.view Glassless Bar-End Mirrors", "Motogadget", "MIRROR", "BIKE",
			"All Bikes", 7600000L, 0.0, 0.0, -0.4, 95, "stock", "#111827", "EPIC",
			"Polished aluminium instead of glass: thin, light and unbreakable.",
			"Mặt nhôm đánh bóng thay kính: mỏng, nhẹ, không sợ vỡ."));
		list.add(gear("gear-132", "Rizoma Spy-Arm Billet Mirrors", "Rizoma", "MIRROR", "BIKE",
			"All Bikes", 8200000L, 0.0, 0.0, -0.3, 95, "stock", "#1F2937", "EPIC",
			"Arrow-shaped mirrors milled from one block of aluminium.",
			"Gương hình mũi tên phay nguyên khối nhôm."));
		list.add(gear("gear-133", "Dunlop Geomax MX33 Motocross Tyres", "Dunlop", "TIRES", "BIKE",
			"Motocross & Enduro", 4600000L, 0.0, 0.0, 0.3, 95, "stock", "#F5C518", "EPIC",
			"Tall knobs that dig into mud and sand.",
			"Gai cao bám sâu vào bùn và cát."));
		list.add(gear("gear-134", "Metzeler ME 888 Marathon Whitewall", "Metzeler", "TIRES", "BIKE",
			"Cruisers, Classics & Scooters", 9400000L, 0.0, 0.0, 0.6, 95, "stock", "#F5F5F4", "EPIC",
			"Classic white band and very long life.",
			"Vành trắng cổ điển, đi rất bền."));
		list.add(gear("gear-135", "Michelin City Grip 2 Scooter Tyres", "Michelin", "TIRES", "BIKE",
			"Scooters", 2900000L, 0.0, 0.0, 0.0, 95, "stock", "#FDE047", "RARE",
			"Rain-proof grip for a daily scooter.",
			"Bám đường ướt tốt cho xe tay ga đi hằng ngày."));
		list.add(gear("gear-136", "Yokohama Advan A052 Semi-Slick", "Yokohama", "TIRES", "CAR",
			"All Cars", 32000000L, 0.0, 0.0, -1.2, 95, "stock", "#EF4444", "LEGENDARY",
			"The time-attack favourite: road legal, close to a slick.",
			"Lốp ruột của dân time-attack: vẫn đi phố được mà gần như lốp trơn."));
		list.add(gear("gear-137", "Pirelli P Zero Trofeo R Yellow", "Pirelli", "TIRES", "CAR",
			"All Cars", 46000000L, 0.0, 0.0, -1.5, 95, "stock", "#F5C518", "LEGENDARY",
			"Track-day tyre with a yellow ring.",
			"Lốp track-day với viền vàng nổi bật."));
		list.add(gear("gear-138", "Brembo M50 Monobloc Calipers Red", "Brembo", "BRAKES", "BIKE",
			"All Bikes", 19900000L, 0.0, 0.0, -0.4, 95, "stock", "#C4101A", "LEGENDARY",
			"Cast from one piece, painted red, with a bite you feel at once.",
			"Heo dầu nguyên khối sơn đỏ, bóp là ăn ngay."));
		list.add(gear("gear-139", "Beringer Aerotec Radial Calipers Gold", "Beringer", "BRAKES", "BIKE",
			"All Bikes", 21500000L, 0.0, 0.0, -0.5, 95, "stock", "#C79A2E", "LEGENDARY",
			"Milled in France, anodised gold, very easy to dose.",
			"Phay CNC tại Pháp, anod vàng, lực phanh rất dễ kiểm soát."));
		list.add(gear("gear-140", "AP Racing Radi-CAL 6-Pot Big Brake Kit", "AP Racing", "BRAKES", "CAR",
			"All Cars", 88000000L, 0.0, 0.0, -3.2, 95, "stock", "#D8D5CD", "LEGENDARY",
			"Six pistons and cooling channels taken from endurance racing.",
			"6 piston cùng khe tản nhiệt lấy từ xe đua đường trường."));
		list.add(gear("gear-141", "Galfer Wave Floating Discs Red Carrier", "Galfer", "BRAKES", "BIKE",
			"All Bikes", 8600000L, 0.0, 0.0, -0.6, 95, "stock", "#C4101A", "EPIC",
			"Wave edge that cleans the pads, on red carriers.",
			"Đĩa lượn sóng tự làm sạch bố thắng, tâm đĩa đỏ."));
		list.add(gear("gear-142", "Showa BFRC-lite Rear Shock", "Showa", "SUSPENSION", "BIKE",
			"All Bikes", 26900000L, 0.0, 0.0, -0.7, 95, "stock", "#DC2626", "LEGENDARY",
			"Balanced-free damping as on factory superbikes.",
			"Phuộc sau công nghệ cân bằng áp như trên superbike nhà máy."));
		list.add(gear("gear-143", "TEIN Flex Z Coilover Kit", "TEIN", "SUSPENSION", "CAR",
			"All Cars", 24500000L, 0.0, 0.0, -2.4, 95, "stock", "#1F9D55", "EPIC",
			"Lower and firmer, with 16 clicks and green springs.",
			"Hạ gầm, cứng cáp hơn, 16 nấc chỉnh, lò xo xanh lá."));
		list.add(gear("gear-144", "Excel Takasago Gold Spoked Wheels", "Excel", "WHEELS", "BIKE",
			"All Bikes", 16500000L, 0.0, 0.0, -1.1, 95, "stock", "#C79A2E", "LEGENDARY",
			"Gold rims on steel spokes, the off-road and scrambler look.",
			"Vành vàng nan hoa, chất cào cào và scrambler."));
		list.add(gear("gear-145", "Performance Machine Chrome Forged Wheels", "Performance Machine", "WHEELS", "BIKE",
			"Harley-Davidson & Cruisers", 48000000L, 0.0, 0.0, -2.0, 95, "stock", "#EEF0F2", "LEGENDARY",
			"Forged, twisted and chromed for the boulevard.",
			"Mâm rèn xoắn mạ chrome cho dân chơi cruiser."));
		list.add(gear("gear-146", "Enkei RPF1 Silver", "Enkei", "WHEELS", "CAR",
			"Tuner Cars & Supercars", 38000000L, 0.0, 0.0, -9.5, 95, "stock", "#C5C8CD", "EPIC",
			"One of the lightest cast wheels ever made.",
			"Một trong những bộ mâm đúc nhẹ nhất từng có."));
		list.add(gear("gear-147", "Work Meister S1 3P Gold", "Work Wheels", "WHEELS", "CAR",
			"Tuner Cars & Supercars", 72000000L, 0.0, 0.0, -5.0, 95, "stock", "#C79A2E", "LEGENDARY",
			"Three-piece five-spoke with a deep polished lip.",
			"Mâm 3 mảnh 5 chấu, lòng sâu bóng loáng."));
		list.add(gear("gear-148", "Time-Attack Turbofan Aero Wheels White", "WayMate Motorsport", "WHEELS", "CAR",
			"Tuner Cars & Supercars", 54000000L, 0.0, 0.0, -3.6, 95, "stock", "#F1F1EE", "LEGENDARY",
			"Fan blades pull hot air out of the brakes, as in the eighties.",
			"Cánh quạt hút khí nóng khỏi phanh như xe đua thập niên 80."));
		list.add(gear("gear-149", "Voltex Type 7 High-Mount GT Wing", "Voltex", "BODY_AERO", "CAR",
			"Tuner Cars & Supercars", 56000000L, 0.0, 0.0, 4.2, 95, "stock", "#1F2937", "LEGENDARY",
			"Tall carbon wing developed in the wind tunnel for Tsukuba.",
			"Cánh gió carbon lắp cao, thử trong hầm gió cho đường đua Tsukuba."));
		list.add(gear("gear-150", "Carbon Ducktail Spoiler", "WayMate Motorsport", "BODY_AERO", "CAR",
			"Tuner Cars & Supercars", 12500000L, 0.0, 0.0, 1.1, 95, "stock", "#1F2937", "EPIC",
			"A small kick of the tail, big change of character.",
			"Đuôi vịt nhỏ gọn mà đổi hẳn dáng xe."));
		list.add(gear("gear-151", "Frame Crash Sliders", "WayMate Motorsport", "BODY_AERO", "BIKE",
			"Sport, Naked, Cruiser & Classic Bikes", 1900000L, 0.0, 0.0, 0.4, 95, "stock", "#111827", "RARE",
			"Hard plastic pucks that save the fairing in a fall.",
			"Cục chống đổ bằng nhựa cứng, cứu dàn áo khi ngã xe."));
		list.add(gear("gear-152", "Roof LED Light Bar 50-inch", "Baja Designs", "LIGHTING", "CAR",
			"Pickups & Off-Road Trucks", 17900000L, 0.0, 0.0, 6.5, 95, "stock", "#F8FAFC", "EPIC",
			"Turns a jungle trail into daylight.",
			"Biến đường rừng ban đêm thành ban ngày."));
		list.add(gear("gear-153", "HKS Super SQV IV Blow-Off Valve", "HKS", "ECU_FILTER", "CAR",
			"Turbocharged Cars", 9800000L, 2.0, 3.0, 0.2, 97, "stock", "#A855F7", "EPIC",
			"Lift off the throttle and hear the famous flutter.",
			"Nhả ga là nghe tiếng xả turbo “chíu chíu” trứ danh."));
		list.add(gear("gear-154", "K&N Open Pod Air Filter", "K&N", "ECU_FILTER", "ALL",
			"All Bikes & Cars", 2400000L, 2.2, 1.8, -0.6, 97, "stock", "#DC2626", "EPIC",
			"No more air box: the engine audibly breathes in when you open the throttle.",
			"Bỏ hộp gió, lên ga là nghe rõ tiếng máy hút gió."));
		list.add(gear("gear-155", "Pops & Bangs Overrun Map", "WayMate Dyno", "ECU_FILTER", "ALL",
			"All Bikes & Cars", 4500000L, 1.0, 0.5, 0.0, 99, "stock", "#F97316", "EPIC",
			"Late ignition on the overrun: crackles, bangs and flames from the exhaust.",
			"Đánh lửa trễ khi nhả ga: pô nổ lách tách, đì đùng và phụt lửa."));

		return list;
	}
}

