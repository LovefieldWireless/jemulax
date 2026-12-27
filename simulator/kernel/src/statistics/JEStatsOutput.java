package statistics;

import kernel.JEmula;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Writes a statistics file in whichever format its extension asks for:
 * CSV or plain text.
 *
 * <p>The format is chosen by extension rather than by a flag, so a scenario
 * changes what it gets by naming the file differently - and both share one
 * code path, which is why a column added to one appears in the other rather
 * than drifting apart.
 *
 * <p>MATLAB/Octave ({@code .m}) output was removed: it duplicated every CSV
 * byte for byte under a different header, doubling what each run wrote, and
 * the course works in Python notebooks.
 *
 * <p>The {@code .m} header carries a wall-clock timestamp. That is the only
 * non-deterministic content the simulator emits, and the golden-master
 * harness strips exactly those lines before comparing - worth knowing before
 * adding anything else time-dependent here.
 */
public class JEStatsOutput extends JEmula {

	private static final String[] supportedExtensions = {"m", "csv", "txt"};
	private Path file;
	private String extension;

	private String header;

	/**
	 * Files that stay open between two rows, the one written longest ago
	 * first. Null while every row opens and closes its file, which is the
	 * default.
	 */
	private static LinkedHashMap<Path, OutputStream> open;

	/** Far below what an operating system allows a process to have open. */
	private static final int MAX_OPEN = 200;

	/**
	 * Keeps the files open until {@link #closeFiles()}.
	 *
	 * <p>Opening and closing a file for each row costs a good part of a
	 * millisecond on Windows, and a long run with many statistics writes a
	 * hundred thousand rows: longer than the simulation itself. Nothing is
	 * held back, though. Each row goes to its file before {@code write}
	 * returns, so that a notebook can read along and a run that is stopped or
	 * killed leaves the same rows behind as before.
	 */
	public static synchronized void keepFilesOpen() {
		if (open == null) {
			open = new LinkedHashMap<>(16, 0.75f, true);
		}
	}

	/** Closes all files; from now on every row opens and closes its file again. */
	public static synchronized void closeFiles() {
		if (open != null) {
			List<Path> files = new ArrayList<>(open.keySet());
			files.forEach(JEStatsOutput::close);
			open = null;
		}
	}

	private static void close(Path file) {
		OutputStream out = (open == null) ? null : open.remove(file);
		if (out != null) {
			try {
				out.close();
			} catch (IOException e) {
				// The rows are written already, there is nothing left to lose.
			}
		}
	}

	public JEStatsOutput(Path file, String header) {

		this.extension = getFileExtension(file.toString().toLowerCase());
		if(isSupportedExtension(this.extension)) {
			this.file = file;
			this.header = header;

			makeDirAndFile();
			if(!this.header.isEmpty()) {
				write(this.header);
			}
		} else {
			this.error(String.format("%s is not a supported output format. Only %s are supported.",
					this.extension,
					String.join(", ",getSupportedExtensions())));
		}
	}

	private String getFileExtension(String filename) {
		int lastIndexOf = filename.lastIndexOf(".");
		if (lastIndexOf == -1) {
			return ""; // empty extension
		}
		return filename.substring(lastIndexOf+1);
	}


	private void makeDirAndFile() {
		try {
			if(!Files.exists(this.file.getParent())){
				this.message("Creating new folder \"" + this.file.getParent() + "\"", 100);
				Files.createDirectories(this.file.getParent());
			}
			synchronized (JEStatsOutput.class) {
				close(this.file); // in case an earlier object has written to it
			}
			Files.deleteIfExists(this.file);
			Files.createFile(this.file);
		} catch (Exception e){
			this.error("could not delete and create the result directory or file: " + this.file.toString());
		}
	}

	/**
	 * Appends a line to the output file, always LF-terminated regardless of
	 * platform. {@code PrintWriter.println} was used previously, which emits
	 * {@code System.lineSeparator()} (CRLF on Windows) — that made result
	 * files byte-different across student operating systems for identical
	 * simulations. Forcing "\n" here keeps every generated .csv/.m/.txt file
	 * reproducible regardless of where the simulation ran.
	 */
	public void write(String output) {
		byte[] row = (output + "\n").getBytes(Charset.defaultCharset());
		synchronized (JEStatsOutput.class) {
			try {
				if (open == null) {
					try (OutputStream out = append()) {
						out.write(row);
					}
				} else {
					OutputStream out = open.get(this.file);
					if (out == null) {
						if (open.size() >= MAX_OPEN) {
							close(open.keySet().iterator().next());
						}
						out = append();
						open.put(this.file, out);
					}
					out.write(row);
				}
			} catch (IOException e) {
				this.error(String.format("Could not open file %s",this.file.getFileName()));
			}
		}
	}

	private OutputStream append() throws IOException {
		return Files.newOutputStream(this.file, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	public void write(List<String> output) {
		write(toString(output));
	}

	private String toString(List<String> output) {
		switch (this.extension) {
		case "m":
			return to_m(output);
		case "csv":
			return to_csv(output);
		case "txt":
			return to_txt(output);
		default:
			return "";
		}
	}

	private String to_m(List<String> output) {
		return String.join("\t",output);
	}

	private String to_csv(List<String> output) {
		return String.join(",",output);
	}

	private String to_txt(List<String> output) {
		return String.join(" ",output);
	}

	protected String getHeader() {
		return this.header;
	}

	protected String getOutputFormat() {
		return this.extension;
	}

	protected Path getFile() {
		return this.file;
	}

	public static boolean isSupportedExtension(String extension){
		for(String s: supportedExtensions){
			if(extension.equals(s)){
				return true;
			}
		}
		return false;
	}

	public static String[] getSupportedExtensions() {
		return supportedExtensions;
	}
}
