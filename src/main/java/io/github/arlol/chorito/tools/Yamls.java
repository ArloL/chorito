package io.github.arlol.chorito.tools;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.emitter.Emitable;
import org.snakeyaml.engine.v2.emitter.Emitter;
import org.snakeyaml.engine.v2.events.CommentEvent;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.events.ScalarEvent;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;
import org.snakeyaml.engine.v2.serializer.Serializer;

public abstract class Yamls {

	private static final Pattern YAML_PATH_ATTRIBUTE_SELECTOR_PATTERN = Pattern
			.compile(
					"(" + "[a-zA-Z]+" + ")" + "\\[" + "(" + "[a-zA-Z]+" + ")"
							+ "=" + "(" + "[a-zA-Z]+" + ")" + "\\]"
			);

	private Yamls() {
	}

	public static Optional<SequenceNode> getKeyAsSequence(
			MappingNode map,
			String key
	) {
		return nodeAsSequence(getKeyAsNode(map, key));
	}

	public static Optional<SequenceNode> getKeyAsSequence(
			Optional<MappingNode> map,
			String key
	) {
		return nodeAsSequence(getKeyAsNode(map, key));
	}

	public static Optional<ScalarNode> getKeyAsScalar(
			MappingNode map,
			String key
	) {
		return getKeyAsScalar(Optional.of(map), key);
	}

	public static Optional<ScalarNode> getKeyAsScalar(
			Optional<MappingNode> map,
			String key
	) {
		return nodeAsScalar(getKeyAsNode(map, key));
	}

	public static Optional<Node> getKeyAsNode(MappingNode map, String key) {
		return getKeyAsNode(Optional.of(map), key);
	}

	public static Optional<Node> getKeyAsNode(
			Optional<MappingNode> map,
			String key
	) {
		return getKeyAsTuple(map, key).map(NodeTuple::getValueNode);
	}

	public static Optional<NodeTuple> getKeyAsTuple(
			Optional<MappingNode> map,
			String key
	) {
		return map.map(MappingNode::getValue)
				.map(List::stream)
				.orElse(Stream.empty())
				.filter(t -> {
					if (t.getKeyNode() instanceof ScalarNode keyNode
							&& key.equals(keyNode.getValue())) {
						return true;
					}
					return false;
				})
				.findFirst();
	}

	public static Optional<String> scalarValue(Optional<Node> node) {
		return nodeAsScalar(node).map(ScalarNode::getValue);
	}

	public static Optional<ScalarNode> nodeAsScalar(Optional<Node> node) {
		return node.filter(n -> n instanceof ScalarNode)
				.map(n -> (ScalarNode) n);
	}

	public static List<MappingNode> nodeAsMap(List<Node> nodes) {
		return nodes.stream().map(Yamls::nodeAsMap).toList();
	}

	public static MappingNode nodeAsMap(Node node) {
		return nodeAsMap(Optional.of(node)).orElseThrow();
	}

	public static Optional<MappingNode> nodeAsMap(Optional<Node> node) {
		return node.filter(n -> n instanceof MappingNode)
				.map(n -> (MappingNode) n);
	}

	public static Optional<SequenceNode> nodeAsSequence(Node node) {
		return nodeAsSequence(Optional.of(node));
	}

	public static Optional<SequenceNode> nodeAsSequence(Optional<Node> node) {
		return node.filter(n -> n instanceof SequenceNode)
				.map(n -> (SequenceNode) n);
	}

	public static SequenceNode newSequence(Node... nodes) {
		return newSequence(new ArrayList<>(List.of(nodes)));
	}

	public static SequenceNode newSequence(List<Node> values) {
		return new SequenceNode(Tag.SEQ, values, FlowStyle.BLOCK);
	}

	public static MappingNode newMap(NodeTuple... nodes) {
		return newMap(new ArrayList<>(List.of(nodes)));
	}

	public static MappingNode newMap(List<NodeTuple> nodes) {
		return new MappingNode(Tag.MAP, nodes, FlowStyle.BLOCK);
	}

	public static ScalarNode newScalar(boolean value) {
		return new ScalarNode(
				Tag.BOOL,
				String.valueOf(value),
				ScalarStyle.PLAIN
		);
	}

	public static ScalarNode newScalar(int value) {
		return new ScalarNode(
				Tag.INT,
				String.valueOf(value),
				ScalarStyle.PLAIN
		);
	}

	public static ScalarNode newScalar(String value) {
		return newScalar(value, ScalarStyle.DOUBLE_QUOTED);
	}

	public static ScalarNode newScalar(String value, ScalarStyle style) {
		return new ScalarNode(Tag.STR, value, style);
	}

	public static NodeTuple newTuple(String key, Node value) {
		return newTuple(newScalar(key, ScalarStyle.PLAIN), value);
	}

	public static NodeTuple newTuple(Node keyNode, Node value) {
		return new NodeTuple(keyNode, value);
	}

	public static Optional<Node> load(String content) {
		LoadSettings loadSettings = LoadSettings.builder()
				.setParseComments(true)
				.build();
		Optional<Node> root = new Composer(
				loadSettings,
				new ParserImpl(
						loadSettings,
						new StreamReader(loadSettings, content)
				)
		).getSingleNode();
		root.ifPresent(node -> {
			placeComments(node, content);
			FoldedBlocks.remember(node, content);
		});
		return root;
	}

	/**
	 * Puts the comments the composer filed against the wrong node back where
	 * they were written, so that a document chorito only reads comes out as it
	 * went in.
	 */
	private static void placeComments(Node root, String content) {
		String[] lines = content.split("\n", -1);
		List<Node> nodes = inDocumentOrder(root, new ArrayList<>());
		restoreBlankLinesAfterBlockScalars(nodes, lines);
		moveLeadingCommentsToSequenceItems(root);
		markWhereSequenceItemCommentsStand(root, lines);
	}

	private static List<Node> inDocumentOrder(Node node, List<Node> nodes) {
		nodes.add(node);
		if (node instanceof MappingNode mappingNode) {
			mappingNode.getValue().forEach(tuple -> {
				inDocumentOrder(tuple.getKeyNode(), nodes);
				inDocumentOrder(tuple.getValueNode(), nodes);
			});
		} else if (node instanceof SequenceNode sequenceNode) {
			sequenceNode.getValue()
					.forEach(item -> inDocumentOrder(item, nodes));
		}
		return nodes;
	}

	/**
	 * Puts back the blank line written above a comment that follows a block
	 * scalar. The scalar swallows the blank lines that end it, so without this
	 * the comment reads as the last line of the script above.
	 */
	private static void restoreBlankLinesAfterBlockScalars(
			List<Node> nodes,
			String[] lines
	) {
		for (Node node : nodes) {
			List<CommentLine> comments = node.getBlockComments();
			if (comments == null || comments.isEmpty() || comments.getFirst()
					.getCommentType() != CommentType.BLOCK) {
				continue;
			}
			node.setBlockComments(
					append(blankLineAbove(lines, comments.getFirst()), comments)
			);
		}
	}

	private static List<CommentLine> blankLineAbove(
			String[] lines,
			CommentLine comment
	) {
		return comment.getStartMark()
				.filter(mark -> mark.getLine() > 0)
				.filter(mark -> lines[mark.getLine() - 1].isBlank())
				.map(
						mark -> List.of(
								new CommentLine(
										Optional.of(atColumn(mark, 0)),
										Optional.of(atColumn(mark, 0)),
										"\n",
										CommentType.BLANK_LINE
								)
						)
				)
				.orElse(List.of());
	}

	/**
	 * Joins two lists of comments in the order they were written, treating the
	 * null a node without comments reports as empty.
	 */
	private static List<CommentLine> append(
			@Nullable List<CommentLine> first,
			@Nullable List<CommentLine> second
	) {
		List<CommentLine> comments = new ArrayList<>();
		if (first != null) {
			comments.addAll(first);
		}
		if (second != null) {
			comments.addAll(second);
		}
		return comments;
	}

	private static boolean startsItsOwnLine(
			String[] lines,
			CommentLine comment
	) {
		return comment.getStartMark().filter(mark -> {
			if (mark.getLine() >= lines.length) {
				return false;
			}
			String line = lines[mark.getLine()];
			return line.substring(0, Math.min(mark.getColumn(), line.length()))
					.isBlank();
		}).isPresent();
	}

	/**
	 * Moves the comment that leads a sequence item off the first key of the
	 * item's mapping, where the composer attaches it, and onto the item itself.
	 *
	 * The emitter writes the {@code -} indicator before it descends into the
	 * mapping, so a comment left on the key can only come out after the
	 * indicator - a heading above a step ends up as the step's first line.
	 *
	 * Carrying it on the item is not enough on its own: see
	 * {@link #markWhereSequenceItemCommentsStand}.
	 */
	private static void moveLeadingCommentsToSequenceItems(Node node) {
		if (node instanceof MappingNode mappingNode) {
			mappingNode.getValue().forEach(tuple -> {
				moveLeadingCommentsToSequenceItems(tuple.getKeyNode());
				moveLeadingCommentsToSequenceItems(tuple.getValueNode());
			});
		} else if (node instanceof SequenceNode sequenceNode) {
			sequenceNode.getValue().forEach(item -> {
				moveLeadingCommentsToSequenceItems(item);
				if (item instanceof MappingNode itemMap) {
					moveLeadingCommentsOffFirstKey(itemMap);
				}
			});
		}
	}

	private static void moveLeadingCommentsOffFirstKey(MappingNode item) {
		item.getValue().stream().findFirst().ifPresent(first -> {
			Node key = first.getKeyNode();
			List<CommentLine> comments = key.getBlockComments();
			if (comments == null || comments.isEmpty()) {
				return;
			}
			item.setBlockComments(append(item.getBlockComments(), comments));
			key.setBlockComments(List.of());
		});
	}

	/**
	 * Rewrites the column of every comment heading a sequence item to say
	 * whether it stood on a line of its own or behind the {@code -}.
	 * <p>
	 * The emitter decides by comparing the column the start mark records with
	 * its own indentation: at or left of it goes above the {@code -}, further
	 * right stays behind it. The two columns come from different files, though.
	 * The mark is where the comment was in the source, and the emitter re-
	 * indents every sequence to sit at its parent key, so a source that indents
	 * its sequences under the key has every comment right of where the emitter
	 * is and each one lands behind the {@code -}. Column 0 is left of any
	 * indentation and the largest column right of it, so the answer no longer
	 * depends on how the source was indented.
	 * <p>
	 * A comment built by hand rather than parsed has no start mark, and lands
	 * behind the {@code -} wherever it is attached.
	 */
	private static void markWhereSequenceItemCommentsStand(
			Node node,
			String[] lines
	) {
		if (node instanceof MappingNode mappingNode) {
			mappingNode.getValue().forEach(tuple -> {
				markWhereSequenceItemCommentsStand(tuple.getKeyNode(), lines);
				markWhereSequenceItemCommentsStand(tuple.getValueNode(), lines);
			});
		} else if (node instanceof SequenceNode sequenceNode) {
			sequenceNode.getValue().forEach(item -> {
				markWhereSequenceItemCommentsStand(item, lines);
				List<CommentLine> comments = item.getBlockComments();
				if (comments != null && !comments.isEmpty()) {
					item.setBlockComments(
							comments.stream()
									.map(
											comment -> markWhereItStands(
													comment,
													lines
											)
									)
									.toList()
					);
				}
			});
		}
	}

	private static CommentLine markWhereItStands(
			CommentLine comment,
			String[] lines
	) {
		int column = startsItsOwnLine(lines, comment) ? 0 : Integer.MAX_VALUE;
		return new CommentLine(
				comment.getStartMark().map(mark -> atColumn(mark, column)),
				comment.getEndMark(),
				comment.getValue(),
				comment.getCommentType()
		);
	}

	private static Mark atColumn(Mark mark, int column) {
		return new Mark(
				mark.getName(),
				mark.getIndex(),
				mark.getLine(),
				column,
				mark.getBuffer(),
				mark.getPointer()
		);
	}

	public static String asString(Optional<Node> root) {
		if (root.isEmpty()) {
			return "";
		}
		var keeper = new BlockScalarKeeper(root.orElseThrow());
		String string = emit(root.orElseThrow(), Optional.of(keeper));
		boolean kept = !keeper.clashes;
		if (!kept) {
			string = emit(root.orElseThrow(), Optional.empty());
		}
		string = string.replaceAll("\n\s+\n", "\n\n");
		if (kept) {
			string = BlockScalarKeeper.restore(string);
		}
		if (string.endsWith("\n")) {
			return string;
		}
		return string + "\n";
	}

	private static String emit(Node root, Optional<BlockScalarKeeper> keeper) {
		DumpSettings dumpSettings = DumpSettings.builder()
				.setDumpComments(true)
				.setSplitLines(false)
				.build();

		YamlStreamToStringWriter writer = new YamlStreamToStringWriter();
		Emitable emitter = new Emitter(dumpSettings, writer);
		Serializer serializer = new Serializer(
				dumpSettings,
				keeper.<Emitable>map(k -> k.around(emitter)).orElse(emitter)
		);
		serializer.emitStreamStart();
		serializer.serializeDocument(root);
		return writer.toString();
	}

	/**
	 * Keeps a scalar that was read as a literal block written as one, and the
	 * lines of a folded block broken where they were.
	 * <p>
	 * The emitter refuses the literal style for a scalar holding a tab or a
	 * space before a line break, and falls back to a double-quoted one-liner:
	 * the same data, but a script nobody can read any more. A tab is ordinary
	 * in a script -- {@code ${VAR%%<tab>*}} is how bash cuts a tab-separated
	 * field -- and both are legal inside a literal block, so the emitter is
	 * handed stand-ins it accepts and the characters are put back in what it
	 * wrote.
	 * <p>
	 * The stand-ins are from the private use area, which no workflow has a
	 * reason to contain. Should one anyway, the document is emitted again
	 * without them rather than risk turning its characters into tabs.
	 */
	private static final class BlockScalarKeeper {

		private static final char TAB = '\uE009';
		private static final char SPACE = '\uE020';
		private static final Pattern SPACE_BEFORE_BREAK = Pattern
				.compile(" (?= *(?:\n|\\z))");

		private final Map<String, String> foldedBlocks;
		private boolean clashes;

		BlockScalarKeeper(Node root) {
			foldedBlocks = FoldedBlocks.byValueInstance(root);
		}

		Emitable around(Emitable emitter) {
			return event -> emitter.emit(keep(event));
		}

		private Event keep(Event event) {
			if (event instanceof CommentEvent comment) {
				notice(comment.getValue());
			}
			if (!(event instanceof ScalarEvent scalar)) {
				return event;
			}
			notice(scalar.getValue());
			if (scalar.getScalarStyle() == ScalarStyle.LITERAL) {
				return withValue(
						scalar,
						SPACE_BEFORE_BREAK
								.matcher(scalar.getValue().replace('\t', TAB))
								.replaceAll(String.valueOf(SPACE))
				);
			}
			if (scalar.getScalarStyle() == ScalarStyle.FOLDED) {
				return withValue(
						scalar,
						foldedBlocks.getOrDefault(
								scalar.getValue(),
								scalar.getValue()
						)
				);
			}
			return event;
		}

		private static ScalarEvent withValue(ScalarEvent scalar, String value) {
			return new ScalarEvent(
					scalar.getAnchor(),
					scalar.getTag(),
					scalar.getImplicit(),
					value,
					scalar.getScalarStyle(),
					scalar.getStartMark(),
					scalar.getEndMark()
			);
		}

		private void notice(String value) {
			if (value.indexOf(TAB) >= 0 || value.indexOf(SPACE) >= 0
					|| value.indexOf(FoldedBlocks.FOLD) >= 0) {
				clashes = true;
			}
		}

		static String restore(String emitted) {
			return FoldedBlocks.restore(emitted)
					.replace(TAB, '\t')
					.replace(SPACE, ' ');
		}

	}

	/**
	 * Remembers where the lines of a folded block were broken. The parser turns
	 * those breaks into spaces, so the value alone cannot tell them from the
	 * spaces between words.
	 */
	private static final class FoldedBlocks {

		static final char FOLD = '\uE00A';

		private static final String PROPERTY = "chorito.folds";
		private static final Pattern FOLDED_LINE = Pattern
				.compile("(?m)^( *)(.*" + FOLD + ".*)$");

		static void remember(Node root, String content) {
			String[] lines = content.split("\r?\n", -1);
			for (Node node : inDocumentOrder(root, new ArrayList<>())) {
				if (node instanceof ScalarNode scalar
						&& scalar.getScalarStyle() == ScalarStyle.FOLDED) {
					markFolds(scalar, lines).ifPresent(
							value -> scalar.setProperty(PROPERTY, value)
					);
				}
			}
		}

		/**
		 * Keyed by the identity of the value: it is all of the node that the
		 * serializer hands on to the event.
		 */
		static Map<String, String> byValueInstance(Node root) {
			Map<String, String> values = new IdentityHashMap<>();
			for (Node node : inDocumentOrder(root, new ArrayList<>())) {
				if (node instanceof ScalarNode scalar && scalar
						.getProperty(PROPERTY) instanceof String marked) {
					values.put(scalar.getValue(), marked);
				}
			}
			return values;
		}

		/**
		 * The value with a stand-in for every space that was a line break, or
		 * nothing if it does not line up with the source or the emitter would
		 * refuse the folded style for it.
		 */
		private static Optional<String> markFolds(
				ScalarNode scalar,
				String[] lines
		) {
			String value = scalar.getValue();
			if (value.indexOf('\t') >= 0 || value.contains(" \n")
					|| value.endsWith(" ") || scalar.getStartMark().isEmpty()) {
				return Optional.empty();
			}
			var marked = new StringBuilder(value);
			int end = value.stripTrailing().length();
			int position = 0;
			int line = scalar.getStartMark().orElseThrow().getLine() + 1;
			for (; position < end; line++) {
				if (line >= lines.length) {
					return Optional.empty();
				}
				String text = lines[line].stripLeading();
				if (text.isEmpty()) {
					continue;
				}
				if (position > 0 && value.charAt(position) == ' ') {
					marked.setCharAt(position, FOLD);
				}
				while (Character.isWhitespace(value.charAt(position))) {
					position++;
				}
				if (!value.startsWith(text, position)) {
					return Optional.empty();
				}
				position += text.length();
			}
			return Optional.of(marked.toString());
		}

		static String restore(String emitted) {
			return FOLDED_LINE.matcher(emitted)
					.replaceAll(
							line -> Matcher.quoteReplacement(
									line.group()
											.replace(
													String.valueOf(FOLD),
													"\n" + line.group(1)
											)
							)
					);
		}

	}

	public static Optional<MappingNode> getKeyAsMap(
			MappingNode map,
			String key
	) {
		return getKeyAsMap(Optional.of(map), key);
	}

	public static Optional<MappingNode> getKeyAsMap(
			Optional<MappingNode> map,
			String key
	) {
		return nodeAsMap(getKeyAsNode(map, key));
	}

	public static Optional<String> scalarValue(Node node) {
		return scalarValue(Optional.of(node));
	}

	public static Consumer<MappingNode> copyValue(
			Optional<MappingNode> template
	) {
		return node -> template
				.ifPresent(value -> node.setValue(value.getValue()));
	}

	@SuppressWarnings("null") // null analysis is unnecessarily complicated
	public static void setKey(MappingNode map, String key, Node node) {
		boolean hasKey = map.getValue()
				.stream()
				.anyMatch(
						t -> t.getKeyNode() instanceof ScalarNode keyNode
								&& key.equals(keyNode.getValue())
				);
		if (hasKey) {
			var newValue = map.getValue().stream().map(t -> {
				if (t.getKeyNode() instanceof ScalarNode keyNode
						&& key.equals(keyNode.getValue())) {
					return new NodeTuple(t.getKeyNode(), node);
				}
				return t;
			}).toList();
			map.setValue(newValue);
		} else {
			var value = new ArrayList<>(map.getValue());
			value.add(newTuple(key, node));
			map.setValue(value);
		}

	}

	public static void removeKey(Optional<MappingNode> map, String key) {
		List<NodeTuple> newValue = map.map(MappingNode::getValue)
				.map(List::stream)
				.orElse(Stream.empty())
				.filter(t -> {
					if (t.getKeyNode() instanceof ScalarNode keyNode
							&& key.equals(keyNode.getValue())) {
						return false;
					}
					return true;
				})
				.toList();
		map.ifPresent(mn -> mn.setValue(newValue));
	}

	public static List<Node> getYamlPath(Node root, String yamlPath) {
		if (yamlPath.startsWith("/")) {
			yamlPath = yamlPath.substring(1);
		}
		List<Node> result = List.of(root);
		for (String pathPart : yamlPath.split("/")) {
			result = result.stream()
					.map(node -> getYamlPathPartResult(node, pathPart))
					.flatMap(List::stream)
					.toList();
		}
		return result;
	}

	private static List<Node> getYamlPathPartResult(
			Node node,
			String pathPart
	) {
		var index = parseInt(pathPart);
		if (index.isPresent()) {
			return nodeAsSequence(node).map(SequenceNode::getValue)
					.map(nodes -> nodes.get(index.orElseThrow()))
					.stream()
					.toList();
		}

		if (node instanceof SequenceNode sequenceNode) {
			return sequenceNode.getValue()
					.stream()
					.map(
							sequenceItem -> getYamlPathPartResult(
									sequenceItem,
									pathPart
							)
					)
					.flatMap(List::stream)
					.toList();
		}

		Matcher attributeSelectorMatcher = YAML_PATH_ATTRIBUTE_SELECTOR_PATTERN
				.matcher(pathPart);
		if (attributeSelectorMatcher.matches()) {
			var key = attributeSelectorMatcher.group(1);
			var attributeKey = attributeSelectorMatcher.group(2);
			var attributeValue = attributeSelectorMatcher.group(3);
			var attributeNode = getKeyAsNode(nodeAsMap(node), key);
			return attributeNode.stream().flatMap(n -> {
				if (n instanceof SequenceNode sequenceNode) {
					return sequenceNode.getValue().stream();
				}
				return Stream.of(n);
			})
					.filter(
							map -> getKeyAsScalar(nodeAsMap(map), attributeKey)
									.filter(
											scalar -> attributeValue
													.equals(scalar.getValue())
									)
									.isPresent()
					)
					.toList();
		}

		return getKeyAsNode(nodeAsMap(node), pathPart).stream().toList();
	}

	private static Optional<Integer> parseInt(String string) {
		try {
			return Optional.of(Integer.parseInt(string));
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
	}

}
