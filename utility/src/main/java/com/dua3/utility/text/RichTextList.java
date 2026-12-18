package com.dua3.utility.text;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A list in rich text. Each list instance identifies a separate sequence of items.
 */
public final class RichTextList {
    /** Run attribute containing the enclosing {@link Item}. */
    public static final String ITEM_ATTRIBUTE = "rich-text-list-item";
    /** Run attribute identifying the displayed marker, including the space following it. */
    public static final String MARKER_ATTRIBUTE = "rich-text-list-marker";

    private final @Nullable Item parent;
    private final boolean ordered;

    /**
     * Creates a list.
     *
     * @param parent the containing item for a nested list, or null for a top-level list
     * @param ordered whether the list uses numbers
     */
    public RichTextList(@Nullable Item parent, boolean ordered) {
        this.parent = parent;
        this.ordered = ordered;
    }

    /** @return whether the list uses numbers */
    public boolean ordered() {
        return ordered;
    }

    /** @return the containing item, or null for a top-level list */
    public @Nullable Item parent() {
        return parent;
    }

    /**
     * An item in a rich-text list.
     *
     * @param list the list this item belongs to
     * @param number the item's number
     */
    public record Item(RichTextList list, int number) {
        /** @return the displayed marker, without its following space */
        public String marker() {
            return list.ordered() ? number + "." : "•";
        }

        /** @return the containing items followed by this item */
        public List<Item> path() {
            List<Item> path = new ArrayList<>();
            for (Item item = this; item != null; item = item.list.parent) {
                path.addFirst(item);
            }
            return path;
        }

        /** @return the 1-based nesting depth */
        public int depth() {
            int depth = 1;
            for (Item item = list.parent; item != null; item = item.list.parent) {
                depth++;
            }
            return depth;
        }
    }

    /**
     * Gets the list item associated with a run.
     *
     * @param run the run
     * @return the item, or null for a run outside a list
     */
    public static Optional<Item> item(Run run) {
        return run.getAttributes().get(ITEM_ATTRIBUTE) instanceof Item item ? Optional.of(item) : Optional.empty();
    }

    /**
     * Tests whether the run displays a list marker.
     *
     * @param run the run
     * @return whether the run displays a list marker
     */
    public static boolean isMarker(Run run) {
        return Boolean.TRUE.equals(run.getAttributes().get(MARKER_ATTRIBUTE));
    }

    /**
     * Gets the list item of the first visible run.
     *
     * @param text the text
     * @return the item, or null if the text starts outside a list or is blank
     */
    public static Optional<Item> firstItem(RichText text) {
        for (Run run : text) {
            if (hasContent(run)) {
                return item(run);
            }
        }
        return Optional.empty();
    }

    /**
     * Tests whether the run contains visible content.
     *
     * @param run the run
     * @return whether the run contains anything beyond whitespace and structural separators
     */
    public static boolean hasContent(Run run) {
        return run.chars().anyMatch(c -> c != RichText.SPLIT_MARKER && !Character.isWhitespace(c));
    }
}
