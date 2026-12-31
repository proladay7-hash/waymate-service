package com.waymate.service.media;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * MediaFile entity.
 * Represents media files uploaded and hosted on Mega.nz cloud storage
 * with local caching for avatars, posts, and real-time chat sharing.
 */
@Entity
@Table(name = "media_files")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class MediaFile extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "file_name")
	private String fileName;

	@Column(name = "original_file_name")
	private String originalFileName;

	@Column(name = "content_type")
	private String contentType;

	@Column(name = "size_bytes")
	private Long sizeBytes;

	/**
	 * Category: AVATAR, POST, CHAT, GENERAL
	 */
	@Column(name = "category")
	@Builder.Default
	private String category = "GENERAL";

	/**
	 * Storage provider: MEGA, LOCAL
	 */
	@Column(name = "storage_provider")
	@Builder.Default
	private String storageProvider = "LOCAL";

	@Column(name = "mega_remote_path")
	private String megaRemotePath;

	@Column(name = "mega_public_url")
	private String megaPublicUrl;

	@Column(name = "local_path")
	private String localPath;

	@Column(name = "uploaded_by_user_id")
	private UUID uploadedByUserId;
}

