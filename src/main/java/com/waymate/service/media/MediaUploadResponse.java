package com.waymate.service.media;

import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MediaUploadResponse {

	private UUID id;
	private String url;
	private String megaPublicUrl;
	private String fileName;
	private String originalFileName;
	private String contentType;
	private Long sizeBytes;
	private String category;
	private String storageProvider;
	private Instant createdAt;

	public static MediaUploadResponse fromEntity(MediaFile mediaFile, String baseUrl) {
		if (mediaFile == null) return null;
		String directUrl = (baseUrl != null ? baseUrl : "") + "/api/v1/media/" + mediaFile.getId();
		return MediaUploadResponse.builder()
			.id(mediaFile.getId())
			.url(directUrl)
			.megaPublicUrl(mediaFile.getMegaPublicUrl())
			.fileName(mediaFile.getFileName())
			.originalFileName(mediaFile.getOriginalFileName())
			.contentType(mediaFile.getContentType())
			.sizeBytes(mediaFile.getSizeBytes())
			.category(mediaFile.getCategory())
			.storageProvider(mediaFile.getStorageProvider())
			.createdAt(mediaFile.getCreatedAt())
			.build();
	}
}

