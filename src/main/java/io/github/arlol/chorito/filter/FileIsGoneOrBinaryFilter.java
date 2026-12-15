package io.github.arlol.chorito.filter;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Path;

import io.github.arlol.chorito.tools.FilesSilent;

public abstract class FileIsGoneOrBinaryFilter {

	private FileIsGoneOrBinaryFilter() {
	}

	/**
	 * Chores rewrite text files as UTF-8, so anything that does not decode as
	 * strict UTF-8 or contains a NUL anywhere is binary. Git's check of the
	 * first 8000 bytes for a NUL lets through PDFs, which then got corrupted.
	 */
	public static boolean fileIsGoneOrBinary(Path path) {
		if (!FilesSilent.exists(path)) {
			return true;
		}
		try (Reader reader = new InputStreamReader(
				FilesSilent.newInputStream(path),
				UTF_8.newDecoder()
		)) {
			char[] buffer = new char[8192];
			int read;
			while ((read = reader.read(buffer)) != -1) {
				for (int i = 0; i < read; i++) {
					if (buffer[i] == 0) {
						return true;
					}
				}
			}
			return false;
		} catch (CharacterCodingException e) {
			return true;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
