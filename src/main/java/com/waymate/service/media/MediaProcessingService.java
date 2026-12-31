package com.waymate.service.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageOutputStream;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * High-performance media compression and resolution scaler.
 * Downscales images and videos to 480p SD resolution (max 854x480 landscape or 480x854 portrait)
 * to minimize Mega.nz cloud storage and local disk consumption.
 */
@Service
@Slf4j
public class MediaProcessingService {

	@Value("${media.scaling.max-long-edge:854}")
	private int maxLongEdge = 854; // Standard 480p 16:9 width

	@Value("${media.scaling.max-short-edge:480}")
	private int maxShortEdge = 480; // Standard 480p height

	@Value("${media.scaling.image-quality:0.80f}")
	private float imageQuality = 0.80f;

	@Value("${media.scaling.video-crf:28}")
	private int videoCrf = 28;

	// Throttles concurrent CPU-heavy FFmpeg transcoding to prevent 100% CPU starvation under peak load
	private final Semaphore videoTranscodeSemaphore = new Semaphore(2, true);

	private Boolean ffmpegAvailable = null;

	private static final Pattern IMAGE_EXT_PATTERN = Pattern.compile("(?i).+\\.(jpe?g|png|webp|bmp|gif)$");
	private static final Pattern VIDEO_EXT_PATTERN = Pattern.compile("(?i).+\\.(mp4|mov|mkv|webm|avi|3gp|flv|m4v|ts)$");

	@Data
	@Builder
	public static class ProcessedResult {
		private Path filePath;
		private String contentType;
		private boolean modified;
		private long originalSizeBytes;
		private long finalSizeBytes;
	}

	/**
	 * Automatically scales image or video to 480p resolution.
	 * If the file is already within 480p bounds, it preserves the file or applies light optimization.
	 */
	public ProcessedResult scaleTo480p(Path filePath, String contentType) {
		if (filePath == null || !Files.exists(filePath)) {
			return ProcessedResult.builder().filePath(filePath).contentType(contentType).build();
		}

		try {
			long size = Files.size(filePath);
			String fileName = filePath.getFileName().toString();

			if (isImage(contentType, fileName)) {
				return scaleImage(filePath, contentType, size);
			} else if (isVideo(contentType, fileName)) {
				return scaleVideo(filePath, contentType, size);
			}
		} catch (Exception e) {
			log.error("Error evaluating media for 480p scaling: {}", e.getMessage(), e);
		}

		try {
			long size = Files.size(filePath);
			return ProcessedResult.builder()
				.filePath(filePath)
				.contentType(contentType)
				.modified(false)
				.originalSizeBytes(size)
				.finalSizeBytes(size)
				.build();
		} catch (Exception ignored) {
			return ProcessedResult.builder().filePath(filePath).contentType(contentType).build();
		}
	}

	/**
	 * Checks whether FFmpeg CLI binary is runnable in system PATH.
	 */
	public synchronized boolean isFfmpegAvailable() {
		if (ffmpegAvailable != null) {
			return ffmpegAvailable;
		}
		try {
			Process process = new ProcessBuilder("ffmpeg", "-version")
				.redirectErrorStream(true)
				.start();
			ffmpegAvailable = process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0;
			if (ffmpegAvailable) {
				log.info("FFmpeg is available for hardware/software 480p video transcoding.");
			}
		} catch (Exception e) {
			ffmpegAvailable = false;
			log.warn("FFmpeg not available: {}", e.getMessage());
		}
		return ffmpegAvailable;
	}

	private boolean isImage(String contentType, String fileName) {
		if (contentType != null && contentType.toLowerCase().startsWith("image/")) {
			return true;
		}
		return IMAGE_EXT_PATTERN.matcher(fileName).matches();
	}

	private boolean isVideo(String contentType, String fileName) {
		if (contentType != null && contentType.toLowerCase().startsWith("video/")) {
			return true;
		}
		return VIDEO_EXT_PATTERN.matcher(fileName).matches();
	}

	/**
	 * Downscales image so that height <= 480 (landscape) or width <= 480 (portrait),
	 * and long edge <= 854.
	 */
	private ProcessedResult scaleImage(Path inputPath, String contentType, long originalSize) {
		try {
			BufferedImage original = ImageIO.read(inputPath.toFile());
			if (original == null) {
				log.warn("ImageIO could not decode image: {}", inputPath);
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}

			int w = original.getWidth();
			int h = original.getHeight();

			int targetW = w;
			int targetH = h;

			if (w >= h) {
				// Landscape or square: short edge is height
				if (h > maxShortEdge) {
					targetH = maxShortEdge;
					targetW = (int) Math.round(((double) w * maxShortEdge) / h);
				}
				if (targetW > maxLongEdge) {
					targetW = maxLongEdge;
					targetH = (int) Math.round(((double) h * maxLongEdge) / w);
				}
			} else {
				// Portrait: short edge is width
				if (w > maxShortEdge) {
					targetW = maxShortEdge;
					targetH = (int) Math.round(((double) h * maxShortEdge) / w);
				}
				if (targetH > maxLongEdge) {
					targetH = maxLongEdge;
					targetW = (int) Math.round(((double) w * maxLongEdge) / h);
				}
			}

			// If already within 480p dimensions and reasonably small, don't re-encode
			if (targetW >= w && targetH >= h && originalSize < 250_000) {
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}

			targetW = Math.max(1, targetW);
			targetH = Math.max(1, targetH);

			boolean hasAlpha = original.getColorModel().hasAlpha();
			int imageType = hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
			BufferedImage scaled = new BufferedImage(targetW, targetH, imageType);

			Graphics2D g2d = scaled.createGraphics();
			g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2d.drawImage(original, 0, 0, targetW, targetH, null);
			g2d.dispose();

			Path tempScaled = Files.createTempFile("scale_480p_", hasAlpha ? ".png" : ".jpg");
			String outContentType = hasAlpha ? "image/png" : "image/jpeg";

			if (!hasAlpha) {
				Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
				if (writers.hasNext()) {
					ImageWriter writer = writers.next();
					try (FileImageOutputStream fios = new FileImageOutputStream(tempScaled.toFile())) {
						writer.setOutput(fios);
						ImageWriteParam param = writer.getDefaultWriteParam();
						param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
						param.setCompressionQuality(imageQuality);
						writer.write(null, new IIOImage(scaled, null, null), param);
					} finally {
						writer.dispose();
					}
				} else {
					ImageIO.write(scaled, "jpg", tempScaled.toFile());
				}
			} else {
				ImageIO.write(scaled, "png", tempScaled.toFile());
			}

			long scaledSize = Files.size(tempScaled);
			if (scaledSize < originalSize || targetW < w || targetH < h) {
				Files.move(tempScaled, inputPath, StandardCopyOption.REPLACE_EXISTING);
				long savedPct = originalSize > 0 ? ((originalSize - scaledSize) * 100 / originalSize) : 0;
				log.info("Scaled image to 480p: {}x{} -> {}x{}, size {} -> {} bytes (saved {}%)",
					w, h, targetW, targetH, originalSize, scaledSize, savedPct);
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(outContentType)
					.modified(true)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(scaledSize)
					.build();
			} else {
				Files.deleteIfExists(tempScaled);
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}
		} catch (Exception e) {
			log.warn("Failed to scale image to 480p: {}. Keeping original file.", e.getMessage());
			return ProcessedResult.builder()
				.filePath(inputPath)
				.contentType(contentType)
				.modified(false)
				.originalSizeBytes(originalSize)
				.finalSizeBytes(originalSize)
				.build();
		}
	}

	/**
	 * Transcodes and downscales video to 480p MP4 via FFmpeg.
	 * Uses H.264 CRF 28 + AAC + faststart for instant streaming and minimal storage.
	 */
	private ProcessedResult scaleVideo(Path inputPath, String contentType, long originalSize) {
		if (!isFfmpegAvailable()) {
			log.warn("FFmpeg is not available in system PATH. Cannot scale video to 480p.");
			return ProcessedResult.builder()
				.filePath(inputPath)
				.contentType(contentType)
				.modified(false)
				.originalSizeBytes(originalSize)
				.finalSizeBytes(originalSize)
				.build();
		}

		boolean permitAcquired = false;
		Path tempScaledMp4 = null;
		try {
			// Acquire fair transcode slot to prevent CPU starvation when multiple users upload at once
			permitAcquired = videoTranscodeSemaphore.tryAcquire(60, TimeUnit.SECONDS);
			if (!permitAcquired) {
				log.warn("Video transcode queue busy (>2 concurrent encodes). Keeping original file without transcoding.");
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}

			tempScaledMp4 = Files.createTempFile("scale_480p_", ".mp4");

			// Smart 480p scaling filter:
			// - Landscape: box max 854x480
			// - Portrait: box max 480x854
			// - trunc(iw/2)*2 ensures even dimensions for libx264
			String vf = "scale='if(gt(iw,ih),min(" + maxLongEdge + ",iw),min(" + maxShortEdge + ",iw))':'if(gt(iw,ih),min(" + maxShortEdge + ",ih),min(" + maxLongEdge + ",ih))':force_original_aspect_ratio=decrease,scale=trunc(iw/2)*2:trunc(ih/2)*2";

			List<String> command = List.of(
				"ffmpeg", "-y",
				"-i", inputPath.toAbsolutePath().toString(),
				"-vf", vf,
				"-c:v", "libx264",
				"-crf", String.valueOf(videoCrf),
				"-preset", "fast",
				"-pix_fmt", "yuv420p",
				"-c:a", "aac",
				"-b:a", "96k",
				"-movflags", "+faststart",
				tempScaledMp4.toAbsolutePath().toString()
			);

			log.info("Starting FFmpeg 480p video transcode on '{}' (original size: {} bytes)...", inputPath.getFileName(), originalSize);
			Process process = new ProcessBuilder(command)
				.redirectErrorStream(true)
				.start();

			// Read process output in background to avoid pipe blocking
			StringBuilder cmdOutput = new StringBuilder();
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
				String line;
				while ((line = reader.readLine()) != null) {
					cmdOutput.append(line).append("\n");
				}
			}

			boolean finished = process.waitFor(180, TimeUnit.SECONDS);
			if (!finished) {
				process.destroyForcibly();
				log.warn("FFmpeg video transcode timed out after 180s for '{}'. Keeping original.", inputPath.getFileName());
				Files.deleteIfExists(tempScaledMp4);
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}

			int exitCode = process.exitValue();
			if (exitCode != 0) {
				log.warn("FFmpeg exited with code {}: {}", exitCode, cmdOutput);
				Files.deleteIfExists(tempScaledMp4);
				return ProcessedResult.builder()
					.filePath(inputPath)
					.contentType(contentType)
					.modified(false)
					.originalSizeBytes(originalSize)
					.finalSizeBytes(originalSize)
					.build();
			}

			long scaledSize = Files.size(tempScaledMp4);
			long savedPct = originalSize > 0 ? ((originalSize - scaledSize) * 100 / originalSize) : 0;
			log.info("Transcoded video to 480p MP4: original {} bytes -> 480p {} bytes (saved {}%)",
				originalSize, scaledSize, savedPct);

			// Rename target to .mp4 if necessary
			Path targetPath = inputPath;
			String originalFileName = inputPath.getFileName().toString();
			if (!originalFileName.toLowerCase().endsWith(".mp4")) {
				int dot = originalFileName.lastIndexOf('.');
				String newName = (dot > 0 ? originalFileName.substring(0, dot) : originalFileName) + ".mp4";
				targetPath = inputPath.getParent().resolve(newName);
				Files.deleteIfExists(inputPath);
			}

			Files.move(tempScaledMp4, targetPath, StandardCopyOption.REPLACE_EXISTING);

			return ProcessedResult.builder()
				.filePath(targetPath)
				.contentType("video/mp4")
				.modified(true)
				.originalSizeBytes(originalSize)
				.finalSizeBytes(scaledSize)
				.build();

		} catch (Exception e) {
			log.error("Failed to transcode video to 480p: {}", e.getMessage(), e);
			if (tempScaledMp4 != null) {
				try {
					Files.deleteIfExists(tempScaledMp4);
				} catch (Exception ignored) {}
			}
			return ProcessedResult.builder()
				.filePath(inputPath)
				.contentType(contentType)
				.modified(false)
				.originalSizeBytes(originalSize)
				.finalSizeBytes(originalSize)
				.build();
		} finally {
			if (permitAcquired) {
				videoTranscodeSemaphore.release();
			}
		}
	}
}

