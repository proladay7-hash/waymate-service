package com.waymate.service.traffic;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Vietnamese names of the road signs that matter while driving, by their code in QCVN 41. */
public final class TrafficSignCatalog {

	private static final Pattern CODE = Pattern.compile("\\b(DP|P|W|R|I)[.\\s]?(\\d{3}[a-z]?)", Pattern.CASE_INSENSITIVE);
	private static final Map<String, String> NAMES = new TreeMap<>();

	static {
		NAMES.put("P.101", "Đường cấm");
		NAMES.put("P.102", "Cấm đi ngược chiều");
		NAMES.put("P.103", "Cấm xe ô tô");
		NAMES.put("P.104", "Cấm xe mô tô");
		NAMES.put("P.106", "Cấm xe ô tô tải");
		NAMES.put("P.111", "Cấm xe gắn máy");
		NAMES.put("P.115", "Hạn chế trọng tải toàn bộ xe");
		NAMES.put("P.117", "Hạn chế chiều cao");
		NAMES.put("P.122", "Dừng lại");
		NAMES.put("R.122", "Dừng lại");
		NAMES.put("P.123a", "Cấm rẽ trái");
		NAMES.put("P.123b", "Cấm rẽ phải");
		NAMES.put("P.124", "Cấm quay đầu xe");
		NAMES.put("P.125", "Cấm vượt");
		NAMES.put("P.127", "Tốc độ tối đa cho phép");
		NAMES.put("P.130", "Cấm dừng xe và đỗ xe");
		NAMES.put("P.131", "Cấm đỗ xe");
		NAMES.put("DP.133", "Hết cấm vượt");
		NAMES.put("DP.134", "Hết tốc độ tối đa cho phép");
		NAMES.put("DP.135", "Hết tất cả các lệnh cấm");
		NAMES.put("W.201", "Chỗ ngoặt nguy hiểm");
		NAMES.put("W.202", "Nhiều chỗ ngoặt nguy hiểm liên tiếp");
		NAMES.put("W.203", "Đường bị thu hẹp");
		NAMES.put("W.204", "Đường hai chiều");
		NAMES.put("W.205", "Đường giao nhau");
		NAMES.put("W.207", "Giao nhau với đường không ưu tiên");
		NAMES.put("W.208", "Giao nhau với đường ưu tiên");
		NAMES.put("W.209", "Giao nhau có tín hiệu đèn");
		NAMES.put("W.210", "Giao nhau với đường sắt có rào chắn");
		NAMES.put("W.211", "Giao nhau với đường sắt không có rào chắn");
		NAMES.put("W.219", "Dốc xuống nguy hiểm");
		NAMES.put("W.220", "Dốc lên nguy hiểm");
		NAMES.put("W.221", "Đường không bằng phẳng");
		NAMES.put("W.222", "Đường trơn");
		NAMES.put("W.224", "Đường người đi bộ cắt ngang");
		NAMES.put("W.225", "Trẻ em");
		NAMES.put("W.227", "Công trường");
		NAMES.put("W.228", "Đá lở");
		NAMES.put("W.233", "Nguy hiểm khác");
		NAMES.put("R.303", "Nơi giao nhau chạy theo vòng xuyến");
		NAMES.put("R.306", "Tốc độ tối thiểu cho phép");
		NAMES.put("R.420", "Bắt đầu khu đông dân cư");
		NAMES.put("R.421", "Hết khu đông dân cư");
	}

	private TrafficSignCatalog() {
	}

	/** Normalised code such as "P.127" from the many spellings found in OpenStreetMap, or {@code null}. */
	public static String codeOf(String trafficSign) {
		if (trafficSign == null) {
			return null;
		}
		Matcher matcher = CODE.matcher(trafficSign.replace("VN:", " "));
		return matcher.find()
			? matcher.group(1).toUpperCase(Locale.ROOT) + "." + matcher.group(2).toLowerCase(Locale.ROOT)
			: null;
	}

	/** Name of the sign, falling back from a variant ("P.103b") to its main number, or {@code null}. */
	public static String nameOf(String code) {
		if (code == null) {
			return null;
		}
		String name = NAMES.get(code);
		return name != null || Character.isDigit(code.charAt(code.length() - 1))
			? name
			: NAMES.get(code.substring(0, code.length() - 1));
	}
}
