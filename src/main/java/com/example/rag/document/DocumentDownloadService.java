package com.example.rag.document;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.example.rag.api.DownloadLink;

/** Resolves seeded and uploaded files so the UI can offer real file downloads. */
@Service
public class DocumentDownloadService {

	private static final Set<String> SPREADSHEET_EXTENSIONS = Set.of("xlsx", "xls", "csv");

	private static final Set<String> ALLOWED_EXTENSIONS = Set.of("txt", "md", "csv", "pdf", "docx", "xlsx", "xls");

	private static final Pattern SAFE_NAME = Pattern.compile("[\\p{L}\\p{N}._() -]+");

	private static final Pattern DOWNLOAD_INTENT = Pattern.compile(
			"\\b(download|export|save|send me|give me|attach|share|provide me|grab|fetch me)\\b",
			Pattern.CASE_INSENSITIVE);

	private static final Pattern SPREADSHEET_WORD = Pattern.compile(
			"\\b(spreadsheet|spreadsheets|excel|xlsx|xls|csv|workbook|worksheets?|sheets?)\\b",
			Pattern.CASE_INSENSITIVE);

	private final Path uploadDir;

	private final ResourcePatternResolver resourcePatternResolver = new PathMatchingResourcePatternResolver();

	@Autowired
	public DocumentDownloadService(
			@Value("${rag.upload-dir:${java.io.tmpdir}/askmorris-uploads}") String uploadDir) {
		this(Path.of(uploadDir).toAbsolutePath().normalize());
	}

	public DocumentDownloadService(Path uploadDir) {
		this.uploadDir = uploadDir.toAbsolutePath().normalize();
	}

	/** Persists the original uploaded bytes so the file can be downloaded later. */
	public void saveUpload(String name, byte[] bytes) throws IOException {
		String clean = cleanName(name);
		if (clean == null) {
			throw new IllegalArgumentException("Unsupported or invalid file name");
		}
		Files.createDirectories(this.uploadDir);
		Path target = this.uploadDir.resolve(clean).normalize();
		if (!this.uploadDir.equals(target.getParent())) {
			throw new IllegalArgumentException("Invalid file name");
		}
		Files.write(target, bytes);
	}

	public List<DownloadLink> availableFiles() {
		Map<String, Resource> files = new LinkedHashMap<>();
		if (Files.isDirectory(this.uploadDir)) {
			try (Stream<Path> paths = Files.list(this.uploadDir)) {
				paths.filter(Files::isRegularFile)
					.map(FileSystemResource::new)
					.filter(resource -> cleanName(resource.getFilename()) != null)
					.sorted(Comparator.comparing(Resource::getFilename))
					.forEach(resource -> files.put(resource.getFilename(), resource));
			}
			catch (IOException ex) {
				// Ignore unreadable upload directory; seeded files are still available.
			}
		}
		classpathFiles().forEach(files::putIfAbsent);
		return files.entrySet()
			.stream()
			.map(entry -> toLink(entry.getKey(), entry.getValue()))
			.sorted(Comparator.comparing(DownloadLink::source))
			.toList();
	}

	public List<DownloadLink> spreadsheets() {
		return availableFiles().stream().filter(link -> isSpreadsheet(link.source())).toList();
	}

	public boolean isSpreadsheet(String name) {
		return SPREADSHEET_EXTENSIONS.contains(extension(name));
	}

	/** Returns the download URL for a file that actually exists, or null otherwise. */
	public String downloadUrl(String name) {
		String clean = cleanName(name);
		return clean != null && resolve(clean).isPresent() ? urlFor(clean) : null;
	}

	private static String urlFor(String clean) {
		return "/api/rag/documents/" + URLEncoder.encode(clean, StandardCharsets.UTF_8).replace("+", "%20")
				+ "/download";
	}

	public Optional<Resource> resolve(String name) {
		String clean = cleanName(name);
		if (clean == null) {
			return Optional.empty();
		}
		Path upload = this.uploadDir.resolve(clean).normalize();
		if (this.uploadDir.equals(upload.getParent()) && Files.isRegularFile(upload)) {
			return Optional.of(new FileSystemResource(upload));
		}
		return Optional.ofNullable(classpathFiles().get(clean));
	}

	/**
	 * Determines which spreadsheet files to offer when the user asks to download one.
	 * Explicitly named files win, then spreadsheets present in the retrieved context,
	 * then all available spreadsheets so the UI can offer a choice.
	 */
	public List<DownloadLink> downloadsForQuestion(String question, List<Document> retrievedDocuments) {
		if (!StringUtils.hasText(question) || !DOWNLOAD_INTENT.matcher(question).find()
				|| !mentionsSpreadsheet(question)) {
			return List.of();
		}
		List<DownloadLink> candidates = spreadsheets();
		if (candidates.isEmpty()) {
			return List.of();
		}
		String lower = question.toLowerCase(Locale.ROOT);
		List<DownloadLink> named = candidates.stream()
			.filter(link -> lower.contains(link.source().toLowerCase(Locale.ROOT)))
			.toList();
		if (!named.isEmpty()) {
			return named;
		}
		Set<String> retrievedSources = retrievedDocuments == null ? Set.of()
				: retrievedDocuments.stream()
					.map(document -> String.valueOf(document.getMetadata().get("source")))
					.collect(Collectors.toSet());
		List<DownloadLink> fromContext = candidates.stream()
			.filter(link -> retrievedSources.contains(link.source()))
			.toList();
		return fromContext.isEmpty() ? candidates : fromContext;
	}

	private boolean mentionsSpreadsheet(String question) {
		if (SPREADSHEET_WORD.matcher(question).find()) {
			return true;
		}
		String lower = question.toLowerCase(Locale.ROOT);
		return spreadsheets().stream().anyMatch(link -> lower.contains(link.source().toLowerCase(Locale.ROOT)));
	}

	private Map<String, Resource> classpathFiles() {
		Map<String, Resource> files = new LinkedHashMap<>();
		try {
			for (Resource resource : this.resourcePatternResolver.getResources("classpath:documents/*")) {
				String name = cleanName(resource.getFilename());
				if (name != null && resource.exists()) {
					files.putIfAbsent(name, resource);
				}
			}
		}
		catch (IOException ex) {
			// Classpath documents are optional.
		}
		return files;
	}

	private DownloadLink toLink(String name, Resource resource) {
		long size;
		try {
			size = resource.contentLength();
		}
		catch (IOException ex) {
			size = -1;
		}
		return new DownloadLink(name, urlFor(name), isSpreadsheet(name) ? "spreadsheet" : "document",
				size < 0 ? null : size);
	}

	private static String cleanName(String raw) {
		String candidate = String.valueOf(raw == null ? "" : raw);
		if (candidate.contains("/") || candidate.contains("\\") || candidate.contains("..")) {
			return null;
		}
		String name = StringUtils.getFilename(StringUtils.cleanPath(candidate));
		if (!StringUtils.hasText(name) || name.startsWith(".")
				|| !SAFE_NAME.matcher(name).matches()) {
			return null;
		}
		return ALLOWED_EXTENSIONS.contains(extension(name)) ? name : null;
	}

	private static String extension(String name) {
		String ext = StringUtils.getFilenameExtension(name);
		return ext == null ? "" : ext.toLowerCase(Locale.ROOT);
	}

}
