package com.waymate.service.media;

import jakarta.annotation.PostConstruct;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Enterprise Mega.nz Cloud Storage & Media Streaming Service for WayMate.
 * 
 * Supports:
 * 1. User avatar uploads (synced to Mega /Root/WayMate/avatars/).
 * 2. Community ride post images & video uploads (synced to Mega /Root/WayMate/posts/).
 * 3. Chat photo & video sharing (synced to Mega /Root/WayMate/chat/).
 * 4. High-performance local caching & HTTP 206 Byte-Range streaming for mobile & web.
 * 5. Automatic graceful local fallback if Mega credentials are not configured.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MegaStorageService {

	private final MediaFileRepository mediaFileRepository;
	private final MediaProcessingService mediaProcessingService;

	@Value("${mega.enabled:true}")
	private boolean megaEnabled;

	@Value("${mega.email:}")
	private String megaEmail;

	@Value("${mega.password:}")
	private String megaPassword;

	@Value("${mega.root-folder:/Root/WayMate}")
	private String megaRootFolder;

	@Value("${mega.cache-dir:media_cache}")
	private String cacheDirPath;

	@Value("${server.port:8781}")
	private String serverPort;

	private Path rootCacheDir;
	private Path megaConfigFile;
	private boolean cliAvailable = false;
	private String cliType = "NONE"; // "MEGACMD", "MEGATOOLS", "NONE"
	private final ExecutorService uploadExecutor = Executors.newFixedThreadPool(4);

	// Resilient sequential FIFO Mega sync queue preventing MEGAcmd daemon collisions and 429 rate limits
	private final BlockingQueue<MegaSyncTask> syncQueue = new LinkedBlockingQueue<>(500);
	private final Set<UUID> inFlightOrQueuedIds = ConcurrentHashMap.newKeySet();
	private final ScheduledExecutorService retryScheduler = Executors.newScheduledThreadPool(1);
	private final ExecutorService megaQueueConsumer = Executors.newSingleThreadExecutor();
	private static final int MAX_SYNC_RETRIES = 4;

	@Data
	@Builder
	@AllArgsConstructor
	@NoArgsConstructor
	public static class MegaSyncTask {
		private UUID mediaId;
		private Path localFilePath;
		private String subFolder;
		private String storedFileName;
		@Builder.Default
		private int attempt = 1;
	}

	private static final Pattern MEGA_URL_PATTERN = Pattern.compile("(https://mega\\.(?:nz|co\\.nz)/[\\w#!?=-]+)");

	@PostConstruct
	public void init() {
		try {
			// Resolve and create cache directories
			rootCacheDir = Paths.get(cacheDirPath).toAbsolutePath().normalize();
			Files.createDirectories(rootCacheDir);
			Files.createDirectories(rootCacheDir.resolve("avatars"));
			Files.createDirectories(rootCacheDir.resolve("posts"));
			Files.createDirectories(rootCacheDir.resolve("chat"));
			Files.createDirectories(rootCacheDir.resolve("general"));
			log.info("Media cache directory initialized at: {}", rootCacheDir);

			// Detect whether official MEGAcmd or megatools CLI is present
			cliAvailable = detectMegaCli();

			// If Mega credentials configured, authenticate or generate config file
			if (isMegaConfigured()) {
				if ("MEGACMD".equals(cliType)) {
					try {
						runMegaCmdDirect("mega-login", megaEmail.trim(), megaPassword.trim());
						log.info("Mega.nz integration ENABLED via official MEGAcmd. Logged in as: {}, Root folder: {}", megaEmail, megaRootFolder);
					} catch (Exception e) {
						log.warn("MEGAcmd initial login check: {}", e.getMessage());
					}
				} else {
					megaConfigFile = rootCacheDir.resolve(".megarc_waymate");
					String megarcContent = String.format("[Login]\nUsername = %s\nPassword = %s\n", megaEmail.trim(), megaPassword.trim());
					Files.writeString(megaConfigFile, megarcContent, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
					log.info("Mega.nz integration ENABLED via megatools. Account: {}, Root folder: {}", megaEmail, megaRootFolder);
				}

				// Pre-create remote directory structure asynchronously
				uploadExecutor.submit(this::ensureRemoteDirectories);

				// Start the sequential cloud sync queue consumer worker
				megaQueueConsumer.submit(this::processSyncQueueLoop);
			} else {
				log.warn("Mega.nz credentials or CLI tool not found/configured. Running in LOCAL STORAGE fallback mode.");
			}
		} catch (Exception e) {
			log.error("Failed to initialize MegaStorageService: {}", e.getMessage(), e);
		}
	}

	public boolean isMegaConfigured() {
		return megaEnabled
			&& megaEmail != null && !megaEmail.trim().isEmpty()
			&& megaPassword != null && !megaPassword.trim().isEmpty()
			&& cliAvailable;
	}

	public boolean isCliAvailable() {
		return cliAvailable;
	}

	public Map<String, Object> getStorageStatus() {
		Map<String, Object> status = new LinkedHashMap<>();
		status.put("megaEnabled", megaEnabled);
		status.put("cliAvailable", cliAvailable);
		status.put("cliType", cliType);
		status.put("megaConfigured", isMegaConfigured());
		status.put("accountEmail", (megaEmail != null && !megaEmail.isBlank()) ? megaEmail.replaceAll("(?<=.{2}).(?=.*@)", "*") : "Not Configured");
		status.put("rootFolder", megaRootFolder);
		status.put("cacheDir", rootCacheDir != null ? rootCacheDir.toString() : cacheDirPath);
		status.put("syncQueuePendingCount", syncQueue.size());
		status.put("inFlightCount", inFlightOrQueuedIds.size());
		return status;
	}

	/**
	 * Detects whether official MEGAcmd (mega-*) or megatools CLI is runnable on the system.
	 */
	private boolean detectMegaCli() {
		// 1. Try official MEGAcmd (mega-whoami, mega-login, mega-put)
		try {
			Process process = new ProcessBuilder("mega-login", "--help")
				.redirectErrorStream(true)
				.start();
			if (process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0) {
				cliType = "MEGACMD";
				log.info("Detected official MEGAcmd CLI tool in system PATH.");
				return true;
			}
		} catch (Exception ignored) {}

		// 2. Try megatools fallback
		String[] commands = new String[] { "megaput", "megatools" };
		for (String cmd : commands) {
			try {
				Process process = new ProcessBuilder(cmd, "--version")
					.redirectErrorStream(true)
					.start();
				int exitCode = process.waitFor();
				if (exitCode == 0) {
					cliType = "MEGATOOLS";
					log.info("Detected Mega CLI tool '{}' in system PATH.", cmd);
					return true;
				}
			} catch (Exception ignored) {}
		}

		cliType = "NONE";
		return false;
	}

	/**
	 * Ensures remote folders exist on Mega: /Root/WayMate/{avatars,posts,chat,general}
	 */
	private void ensureRemoteDirectories() {
		if (!isMegaConfigured()) return;
		try {
			if ("MEGACMD".equals(cliType)) {
				runMegaCmdDirect("mega-mkdir", "-p",
					megaRootFolder,
					megaRootFolder + "/avatars",
					megaRootFolder + "/posts",
					megaRootFolder + "/chat",
					megaRootFolder + "/general"
				);
			} else {
				runCliCommand("megamkdir", megaRootFolder);
				runCliCommand("megamkdir", megaRootFolder + "/avatars");
				runCliCommand("megamkdir", megaRootFolder + "/posts");
				runCliCommand("megamkdir", megaRootFolder + "/chat");
				runCliCommand("megamkdir", megaRootFolder + "/general");
			}
			log.info("Ensured Mega remote folders exist under {}", megaRootFolder);
		} catch (Exception e) {
			log.warn("Remote directory check note: {}", e.getMessage());
		}
	}

	/** Callers use "AVATAR"/"POST" and "AVATARS"/"POSTS" interchangeably; both belong to the same folder. */
	private static String folderFor(String category) {
		return switch (category != null ? category.trim().toUpperCase() : "") {
			case "AVATAR", "AVATARS" -> "avatars";
			case "POST", "POSTS" -> "posts";
			case "CHAT" -> "chat";
			default -> "general";
		};
	}

	/**
	 * Upload a file (avatar, post media, or chat attachment).
	 * Saves locally first for instant availability, then syncs to Mega.nz in the background.
	 */
	public MediaUploadResponse uploadMedia(MultipartFile file, String category, UUID uploadedByUserId) {
		if (file == null || file.isEmpty()) {
			throw new IllegalArgumentException("Cannot upload an empty file");
		}

		String cleanCategory = (category != null && !category.isBlank()) ? category.toUpperCase().trim() : "GENERAL";
		String subFolder = folderFor(cleanCategory);

		UUID mediaId = UUID.randomUUID();
		String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.bin";
		String extension = "";
		int dotIdx = originalFilename.lastIndexOf('.');
		if (dotIdx >= 0) {
			extension = originalFilename.substring(dotIdx).toLowerCase();
		}

		String storedFileName = mediaId + extension;
		Path targetSubDir = rootCacheDir.resolve(subFolder);
		Path localFilePath = targetSubDir.resolve(storedFileName);

		try {
			// Save to local cache
			Files.copy(file.getInputStream(), localFilePath, StandardCopyOption.REPLACE_EXISTING);

			String contentType = file.getContentType();
			if (contentType == null || contentType.isBlank()) {
				contentType = Files.probeContentType(localFilePath);
				if (contentType == null) contentType = "application/octet-stream";
			}

			// Automatically downscale image or transcode video to 480p to minimize storage usage
			MediaProcessingService.ProcessedResult processed = mediaProcessingService.scaleTo480p(localFilePath, contentType);
			if (processed.isModified()) {
				localFilePath = processed.getFilePath();
				storedFileName = localFilePath.getFileName().toString();
				contentType = processed.getContentType();
			}

			long finalSizeBytes = Files.size(localFilePath);

			// Create the MediaFile row
			MediaFile media = MediaFile.builder()
				.id(mediaId)
				.fileName(storedFileName)
				.originalFileName(originalFilename)
				.contentType(contentType)
				.sizeBytes(finalSizeBytes)
				.category(cleanCategory)
				.storageProvider(isMegaConfigured() ? "MEGA_PENDING" : "LOCAL")
				.localPath(localFilePath.toString())
				.uploadedByUserId(uploadedByUserId)
				.build();

			media = mediaFileRepository.save(media);
			log.info("Saved MediaFile '{}' ({}, {} bytes [480p], category: {})", storedFileName, contentType, finalSizeBytes, cleanCategory);

			// Queue background synchronization to Mega.nz cloud storage (serialized, rate-limit safe)
			if (isMegaConfigured()) {
				enqueueSync(MegaSyncTask.builder()
					.mediaId(mediaId)
					.localFilePath(localFilePath)
					.subFolder(subFolder)
					.storedFileName(storedFileName)
					.attempt(1)
					.build());
			}

			return MediaUploadResponse.fromEntity(media, "");
		} catch (IOException e) {
			log.error("Failed to store media file: {}", e.getMessage(), e);
			throw new RuntimeException("Failed to upload media file: " + e.getMessage());
		}
	}

	/**
	 * Enqueues a media file for background Mega.nz synchronization.
	 * Returns true if enqueued, false if already queued or queue is full.
	 */
	public boolean enqueueSync(MegaSyncTask task) {
		if (task == null || task.getMediaId() == null) return false;
		if (inFlightOrQueuedIds.add(task.getMediaId())) {
			boolean offered = syncQueue.offer(task);
			if (!offered) {
				inFlightOrQueuedIds.remove(task.getMediaId());
				log.warn("[MegaQueue] Queue capacity reached (500). Task for '{}' dropped.", task.getStoredFileName());
				return false;
			}
			log.info("[MegaQueue] Enqueued '{}' for Mega cloud sync (pending queue size: {})", task.getStoredFileName(), syncQueue.size());
			return true;
		}
		return false;
	}

	/**
	 * Continuous consumer loop processing Mega.nz uploads sequentially.
	 * Guarantees zero socket collisions in MEGAcmd and eliminates Mega API 429 rate limit errors.
	 */
	private void processSyncQueueLoop() {
		log.info("Started Mega.nz background synchronization queue consumer worker.");
		while (!Thread.currentThread().isInterrupted()) {
			try {
				MegaSyncTask task = syncQueue.take();
				boolean success = false;
				try {
					success = syncToMega(task.getMediaId(), task.getLocalFilePath(), task.getSubFolder(), task.getStoredFileName());
				} catch (Exception e) {
					log.error("[MegaQueue] Error syncing '{}': {}", task.getStoredFileName(), e.getMessage());
				}

				if (!success) {
					handleSyncFailure(task);
				} else {
					inFlightOrQueuedIds.remove(task.getMediaId());
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			} catch (Exception e) {
				log.error("[MegaQueue] Unexpected queue loop error: {}", e.getMessage(), e);
			}
		}
	}

	/**
	 * Handles retry scheduling with exponential backoff when Mega returns temporary throttling or errors.
	 */
	private void handleSyncFailure(MegaSyncTask task) {
		if (task.getAttempt() < MAX_SYNC_RETRIES) {
			int nextAttempt = task.getAttempt() + 1;
			long delaySec = switch (task.getAttempt()) {
				case 1 -> 3;
				case 2 -> 8;
				case 3 -> 20;
				default -> 45;
			};
			log.warn("[MegaQueue] Mega sync failed for '{}' (attempt {}/{}). Retrying in {} seconds...",
				task.getStoredFileName(), task.getAttempt(), MAX_SYNC_RETRIES, delaySec);
			task.setAttempt(nextAttempt);
			retryScheduler.schedule(() -> {
				if (!syncQueue.offer(task)) {
					log.warn("[MegaQueue] Queue full, dropped retry for '{}'", task.getStoredFileName());
					inFlightOrQueuedIds.remove(task.getMediaId());
				}
			}, delaySec, TimeUnit.SECONDS);
		} else {
			log.error("[MegaQueue] Max retries ({}) exhausted for '{}'. Preserving safely in local storage cache.",
				MAX_SYNC_RETRIES, task.getStoredFileName());
			inFlightOrQueuedIds.remove(task.getMediaId());
			mediaFileRepository.findById(task.getMediaId()).ifPresent(media -> {
				media.setStorageProvider("MEGA_FAILED");
				mediaFileRepository.save(media);
			});
		}
	}

	/**
	 * Periodic reconciler running every 3 minutes.
	 * Looks for any un-synced or failed uploads and enqueues them for Mega sync.
	 */
	@Scheduled(fixedDelay = 180_000, initialDelay = 45_000)
	public void reconcilePendingUploads() {
		if (!isMegaConfigured()) return;
		try {
			List<MediaFile> pending = mediaFileRepository.findByStorageProviderIn(List.of("MEGA_PENDING", "MEGA_FAILED"));
			if (pending == null || pending.isEmpty()) return;
			log.info("[MegaReconciler] Found {} pending/failed media file(s) to reconcile.", pending.size());
			for (MediaFile media : pending) {
				Path path = resolveLocalFilePath(media);
				if (path != null && Files.exists(path) && !inFlightOrQueuedIds.contains(media.getId())) {
					enqueueSync(MegaSyncTask.builder()
						.mediaId(media.getId())
						.localFilePath(path)
						.subFolder(folderFor(media.getCategory()))
						.storedFileName(media.getFileName())
						.attempt(1)
						.build());
				}
			}
		} catch (Exception e) {
			log.warn("[MegaReconciler] Reconciliation check error: {}", e.getMessage());
		}
	}

	/**
	 * Uploads local file to Mega.nz and exports a public link.
	 * Returns true on success, false on failure (triggering retry).
	 */
	private boolean syncToMega(UUID mediaId, Path localFilePath, String subFolder, String storedFileName) {
		try {
			String remoteFolder = megaRootFolder + "/" + subFolder;
			String remoteFilePath = remoteFolder + "/" + storedFileName;

			log.info("Uploading '{}' to Mega cloud path '{}'...", storedFileName, remoteFilePath);

			String publicUrl = null;
			if ("MEGACMD".equals(cliType)) {
				// 1. Upload via official mega-put
				List<String> putOutput = runMegaCmdDirect("mega-put", localFilePath.toString(), remoteFolder + "/");
				log.info("Uploaded '{}' to Mega: {}", storedFileName, String.join(" ", putOutput));

				// 2. Export public link via mega-export -a -f
				try {
					List<String> expOutput = runMegaCmdDirect("mega-export", "-a", "-f", remoteFilePath);
					for (String line : expOutput) {
						Matcher matcher = MEGA_URL_PATTERN.matcher(line);
						if (matcher.find()) {
							publicUrl = matcher.group(1);
							break;
						}
					}
				} catch (Exception expErr) {
					log.warn("Export public link note for '{}': {}", storedFileName, expErr.getMessage());
				}
			} else {
				// Megatools fallback
				List<String> putOutput = runCliCommand("megaput", "--path", remoteFolder, localFilePath.toString());
				log.info("Uploaded '{}' to Mega: {}", storedFileName, String.join(" ", putOutput));

				List<String> lsOutput = runCliCommand("megals", "-e", remoteFilePath);
				for (String line : lsOutput) {
					Matcher matcher = MEGA_URL_PATTERN.matcher(line);
					if (matcher.find()) {
						publicUrl = matcher.group(1);
						break;
					}
				}
			}

			// 3. Update the MediaFile row
			final String exportedUrl = publicUrl;
			mediaFileRepository.findById(mediaId).ifPresent(media -> {
				media.setStorageProvider("MEGA");
				media.setMegaRemotePath(remoteFilePath);
				media.setMegaPublicUrl(exportedUrl);
				mediaFileRepository.save(media);
				log.info("Successfully synced MediaFile '{}' to Mega! Public link: {}", storedFileName, exportedUrl);
			});
			return true;
		} catch (Exception e) {
			log.error("Background sync to Mega failed for mediaId {}: {}", mediaId, e.getMessage());
			return false;
		}
	}

	/**
	 * Retrieves and streams media file for web & mobile display.
	 * Supports full HTTP 206 Partial Content (Byte-Range) for videos.
	 */
	public ResponseEntity<?> streamMedia(UUID mediaId, HttpHeaders requestHeaders) {
		MediaFile media = mediaFileRepository.findById(mediaId)
			.orElseThrow(() -> new IllegalArgumentException("Media file not found with ID: " + mediaId));

		Path filePath = resolveLocalFilePath(media);
		if (filePath == null || !Files.exists(filePath)) {
			// Try to recover file from Mega.nz if missing from local cache
			filePath = tryRestoreFromMega(media);
			if (filePath == null || !Files.exists(filePath)) {
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Media file content is unavailable");
			}
		}

		long fileSize;
		try {
			fileSize = Files.size(filePath);
		} catch (IOException e) {
			fileSize = media.getSizeBytes() != null ? media.getSizeBytes() : 0L;
		}

		String contentType = media.getContentType() != null ? media.getContentType() : "application/octet-stream";
		MediaType mediaType;
		try {
			mediaType = MediaType.parseMediaType(contentType);
		} catch (Exception e) {
			mediaType = MediaType.APPLICATION_OCTET_STREAM;
		}

		FileSystemResource resource = new FileSystemResource(filePath.toFile());

		// Check for Range header (standard for video streaming / scrubbing)
		List<HttpRange> ranges = requestHeaders.getRange();
		if (ranges != null && !ranges.isEmpty()) {
			HttpRange range = ranges.get(0);
			long start = range.getRangeStart(fileSize);
			long end = range.getRangeEnd(fileSize);
			long rangeLength = Math.min(1024 * 1024 * 2, (end - start) + 1); // Up to 2MB chunk per slice

			ResourceRegion region = new ResourceRegion(resource, start, rangeLength);
			return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
				.contentType(mediaType)
				.header(HttpHeaders.ACCEPT_RANGES, "bytes")
				.header(HttpHeaders.CACHE_CONTROL, "public, max-age=604800")
				.body(region);
		}

		// Full file streaming (for images, avatars, or full video download)
		return ResponseEntity.ok()
			.contentType(mediaType)
			.header(HttpHeaders.ACCEPT_RANGES, "bytes")
			.header(HttpHeaders.CACHE_CONTROL, "public, max-age=604800")
			.header(HttpHeaders.CONTENT_LENGTH, String.valueOf(fileSize))
			.body(resource);
	}

	/**
	 * Resolves local cached file path from MediaFile entity.
	 */
	private Path resolveLocalFilePath(MediaFile media) {
		if (media.getLocalPath() != null) {
			Path p = Paths.get(media.getLocalPath());
			if (Files.exists(p)) return p;
		}
		// Fallback check by category folder
		String sub = folderFor(media.getCategory());
		Path p = rootCacheDir.resolve(sub).resolve(media.getFileName());
		if (Files.exists(p)) return p;

		// Older uploads were all stored in "general"
		p = rootCacheDir.resolve("general").resolve(media.getFileName());
		if (Files.exists(p)) return p;

		// Check root cache dir
		p = rootCacheDir.resolve(media.getFileName());
		if (Files.exists(p)) return p;

		return null;
	}

	/**
	 * Downloads file from Mega into local cache if missing.
	 */
	private Path tryRestoreFromMega(MediaFile media) {
		if (!isMegaConfigured()) return null;

		String sub = folderFor(media.getCategory());
		Path targetPath = rootCacheDir.resolve(sub).resolve(media.getFileName());

		try {
			if ("MEGACMD".equals(cliType)) {
				if (media.getMegaRemotePath() != null && !media.getMegaRemotePath().isBlank()) {
					log.info("Restoring media file '{}' from Mega remote path: {}", media.getFileName(), media.getMegaRemotePath());
					runMegaCmdDirect("mega-get", media.getMegaRemotePath(), targetPath.getParent().toString() + "/");
				}
			} else {
				if (media.getMegaPublicUrl() != null && !media.getMegaPublicUrl().isBlank()) {
					log.info("Restoring media file '{}' from Mega public link: {}", media.getFileName(), media.getMegaPublicUrl());
					runCliCommand("megadl", "--no-progress", "--path", targetPath.toString(), media.getMegaPublicUrl());
				} else if (media.getMegaRemotePath() != null && !media.getMegaRemotePath().isBlank()) {
					log.info("Restoring media file '{}' from Mega remote path: {}", media.getFileName(), media.getMegaRemotePath());
					runCliCommand("megaget", "--no-progress", "--path", targetPath.toString(), media.getMegaRemotePath());
				}
			}

			if (Files.exists(targetPath)) {
				media.setLocalPath(targetPath.toString());
				mediaFileRepository.save(media);
				return targetPath;
			}
		} catch (Exception e) {
			log.error("Failed to restore media from Mega: {}", e.getMessage());
		}
		return null;
	}

	/**
	 * Executes an official MEGAcmd command directly using persistent background session.
	 */
	private List<String> runMegaCmdDirect(String commandName, String... args) throws IOException, InterruptedException {
		List<String> cmd = new ArrayList<>();
		cmd.add(commandName);
		cmd.addAll(Arrays.asList(args));

		ProcessBuilder pb = new ProcessBuilder(cmd);
		pb.redirectErrorStream(true);
		Process process = pb.start();

		List<String> outputLines = runToCompletion(process, 120);
		if (outputLines == null) {
			throw new IOException("MEGAcmd '" + commandName + "' timed out after 120s");
		}

		if (process.exitValue() != 0) {
			String combined = String.join("\n", outputLines);
			if (!combined.toLowerCase().contains("already exists")) {
				throw new IOException("MEGAcmd '" + commandName + "' failed (exit " + process.exitValue() + "): " + combined);
			}
		}

		return outputLines;
	}

	/**
	 * Executes a megatools CLI command with proper config and flags.
	 */
	private List<String> runCliCommand(String commandName, String... args) throws IOException, InterruptedException {
		List<String> cmd = new ArrayList<>();
		cmd.add(commandName);

		if (megaConfigFile != null && Files.exists(megaConfigFile)) {
			cmd.add("--config");
			cmd.add(megaConfigFile.toString());
		} else if (megaEmail != null && !megaEmail.isBlank()) {
			cmd.add("-u");
			cmd.add(megaEmail.trim());
			cmd.add("-p");
			cmd.add(megaPassword != null ? megaPassword.trim() : "");
		}

		cmd.addAll(Arrays.asList(args));

		ProcessBuilder pb = new ProcessBuilder(cmd);
		pb.redirectErrorStream(true);
		Process process = pb.start();

		List<String> outputLines = runToCompletion(process, 45);
		if (outputLines == null) {
			throw new IOException("Command '" + commandName + "' timed out after 45s");
		}

		if (process.exitValue() != 0) {
			String combined = String.join("\n", outputLines);
			// megamkdir exit code 1 can just mean folder already exists, which is acceptable
			if (!commandName.equals("megamkdir") || !combined.toLowerCase().contains("already exists")) {
				log.warn("Command '{}' exited with code {}: {}", commandName, process.exitValue(), combined);
			}
		}

		return outputLines;
	}

	/**
	 * Collects the output of a command, or returns {@code null} after killing it when it takes too long.
	 * The output is read on another thread because reading blocks until the process ends: read inline, a
	 * hanging command would block the upload queue forever and the timeout would never be reached.
	 */
	private static List<String> runToCompletion(Process process, int timeoutSeconds) throws InterruptedException {
		List<String> lines = Collections.synchronizedList(new ArrayList<>());
		Thread reader = Thread.ofVirtual().start(() -> {
			try (BufferedReader output = process.inputReader()) {
				output.lines().forEach(lines::add);
			} catch (IOException | UncheckedIOException e) {
				log.debug("Command output closed: {}", e.getMessage());
			}
		});
		if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
			process.destroyForcibly();
			return null;
		}
		reader.join(2000);
		return new ArrayList<>(lines);
	}
}
