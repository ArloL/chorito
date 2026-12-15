package io.github.arlol.chorito.chores;

import java.nio.file.Path;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.ExistingFileUpdater;

public class GitAttributesChore implements Chore {

	private static final String GITATTRIBUTES = """
			# See https://git-scm.com/docs/gitattributes for more about gitattributes files.

			*        text=auto eol=lf
			*.bat    text      eol=crlf
			*.cmd    text      eol=crlf
			*.ps1    text      eol=crlf
			*.sh     text      eol=lf
			""";

	// git's diff checks only the first 8000 bytes for a NUL, which a PDF's
	// text header passes
	private static final String PDF = """
			*.pdf    binary
			""";

	@Override
	public ChoreContext doit(ChoreContext context) {
		Path path = context.resolve(".gitattributes");
		boolean hasPdf = context.files()
				.stream()
				.anyMatch(file -> file.toString().endsWith(".pdf"));
		ExistingFileUpdater
				.update(path, hasPdf ? GITATTRIBUTES + PDF : GITATTRIBUTES);
		return context.refresh();
	}

}
