package com.dua3.utility.ui;

/**
 * Toolkit-agnostic API for editable rich-text panes.
 */
public interface RichTextEditorPane extends RichTextPane {

    /**
     * Controls available in the rich-text editing toolbar.
     */
    enum ToolbarControl {
        /** Cuts the selection to the clipboard. */
        CUT,
        /** Copies the selection to the clipboard. */
        COPY,
        /** Inserts the clipboard contents. */
        PASTE,
        /** Reverses the last edit. */
        UNDO,
        /** Reapplies the last undone edit. */
        REDO,
        /** Decreases paragraph indentation. */
        DECREASE_INDENTATION,
        /** Increases paragraph indentation. */
        INCREASE_INDENTATION,
        /** Selects the font family. */
        FONT_FAMILY,
        /** Sets the font size. */
        FONT_SIZE,
        /** Toggles bold formatting. */
        BOLD,
        /** Toggles italic formatting. */
        ITALIC,
        /** Toggles underline formatting. */
        UNDERLINE,
        /** Toggles strikethrough formatting. */
        STRIKETHROUGH,
        /** Selects the text color. */
        TEXT_COLOR,
        /** Selects the background color behind the text. */
        BACKGROUND_COLOR
    }

    /**
     * Returns whether pressing the ENTER key inserts a newline.
     *
     * @return true if ENTER inserts a newline
     */
    boolean isEnterKeyInsertsNewline();

    /**
     * Configures ENTER key behavior.
     *
     * @param value true if ENTER should insert a newline, false to leave ENTER handling to outer controls
     */
    void setEnterKeyInsertsNewline(boolean value);
}
