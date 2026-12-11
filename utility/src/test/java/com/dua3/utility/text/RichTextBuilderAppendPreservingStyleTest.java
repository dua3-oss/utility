// Copyright (c) 2019 Axel Howind
//
// This software is released under the MIT License.
// https://opensource.org/licenses/MIT

package com.dua3.utility.text;

import com.dua3.utility.data.Color;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RichTextBuilderAppendPreservingStyleTest {

    @Test
    void preservesEveryRangeOfRichTextSources() {
        RichTextBuilder sourceBuilder = createSource();
        RichText source = sourceBuilder.toRichText();
        RichText sliced = source.subSequence(1, source.length() - 1);

        for (CharSequence input : List.of(source, sourceBuilder, new RichSequence(source), sliced,
                sliced.subSequence(1, sliced.length() - 1))) {
            RichText expected = ((ToRichText) input).toRichText();
            for (int start = 0; start <= expected.length(); start++) {
                for (int end = start; end <= expected.length(); end++) {
                    RichTextBuilder target = new RichTextBuilder();
                    target.append("<");
                    assertSame(target, target.appendPreservingStyle(input, start, end));
                    target.append(">");

                    RichText actual = target.toRichText();
                    String range = input.getClass().getSimpleName() + " [" + start + ", " + end + ")";
                    assertEquals("<" + expected.toString().substring(start, end) + ">", actual.toString(), range);
                    assertEquals(Map.of(), actual.attributesAt(0), range);
                    for (int i = start; i < end; i++) {
                        assertEquals(expected.attributesAt(i), actual.attributesAt(1 + i - start), range + " at " + i);
                    }
                    assertEquals(Map.of(), actual.attributesAt(actual.length() - 1), range);
                }
            }
        }
        assertEquals("pab\nCD\tef\nq", sourceBuilder.toString());
        RichText sourceAfter = sourceBuilder.toRichText();
        for (int i = 0; i < source.length(); i++) {
            assertEquals(source.attributesAt(i), sourceAfter.attributesAt(i));
        }
    }

    @Test
    void preservesRunAttributesAndOffsetsForEveryRange() {
        Run run = createSource().toRichText().runs().get(1);
        assertEquals("ab\n", run.toString());
        for (int start = 0; start <= run.length(); start++) {
            for (int end = start; end <= run.length(); end++) {
                RichTextBuilder target = new RichTextBuilder();
                target.append("<").appendPreservingStyle(run, start, end).append(">");
                RichText actual = target.toRichText();
                assertEquals("<" + run.toString().substring(start, end) + ">", actual.toString());
                for (int i = start; i < end; i++) {
                    assertEquals(run.attributes(), actual.attributesAt(1 + i - start));
                }
                assertEquals(Map.of(), actual.attributesAt(actual.length() - 1));
            }
        }
    }

    @Test
    void mergesSourceAndDestinationAttributesAndRestoresDestinationState() {
        RichTextBuilder source = new RichTextBuilder();
        source.push(Style.BOLD).push(Style.COLOR, Color.RED).push("source-only", 42).append("abc")
                .pop("source-only").pop(Style.COLOR).pop(Style.BOLD).append("d");

        RichTextBuilder target = new RichTextBuilder();
        target.push(Style.ITALIC).push(Style.COLOR, Color.BLUE).push("target-only", true).append("<");
        target.appendPreservingStyle(source.toRichText(), 1, 4).append(">");
        target.pop("target-only").pop(Style.COLOR).pop(Style.ITALIC).append("!");

        RichText actual = target.toRichText();
        assertEquals("<bcd>!", actual.toString());
        assertEquals(List.of(Style.ITALIC), actual.stylesAt(0));
        for (int i = 1; i <= 2; i++) {
            assertEquals(List.of(Style.ITALIC, Style.BOLD), actual.stylesAt(i));
            assertEquals(Color.RED, actual.attributesAt(i).get(Style.COLOR));
            assertEquals(42, actual.attributesAt(i).get("source-only"));
            assertEquals(true, actual.attributesAt(i).get("target-only"));
        }
        for (int i : new int[]{0, 3, 4}) {
            assertEquals(List.of(Style.ITALIC), actual.stylesAt(i));
            assertEquals(Color.BLUE, actual.attributesAt(i).get(Style.COLOR));
            assertEquals(true, actual.attributesAt(i).get("target-only"));
            assertNull(actual.attributesAt(i).get("source-only"));
        }
        assertEquals(Map.of(), actual.attributesAt(5));
    }

    @Test
    void handlesPlainSequencesAndNullWithActiveAttributes() {
        CharSequence[] inputs = {"abcdef", new StringBuilder("abcdef"), null};
        for (CharSequence input : inputs) {
            String text = input == null ? "null" : input.toString();
            for (int start = 0; start <= text.length(); start++) {
                for (int end = start; end <= text.length(); end++) {
                    RichTextBuilder target = new RichTextBuilder();
                    target.push("marker", 7).append("<");
                    assertSame(target, target.appendPreservingStyle(input, start, end));
                    target.append(">").pop("marker").append("!");
                    RichText actual = target.toRichText();
                    assertEquals("<" + text.substring(start, end) + ">!", actual.toString());
                    for (int i = 0; i < actual.length() - 1; i++) {
                        assertEquals(7, actual.attributesAt(i).get("marker"));
                    }
                    assertEquals(Map.of(), actual.attributesAt(actual.length() - 1));
                }
            }
        }
    }

    @Test
    void supportsAppendingFromItself() {
        RichTextBuilder builder = createSource();
        RichText before = builder.toRichText();
        builder.appendPreservingStyle(builder, 2, 8);
        RichText after = builder.toRichText();
        assertEquals(before.toString() + before.toString().substring(2, 8), after.toString());
        for (int i = 2; i < 8; i++) {
            assertEquals(before.attributesAt(i), after.attributesAt(before.length() + i - 2));
        }
    }

    @Test
    void repeatedAppendsReconstructStyledUnicodeText() {
        RichTextBuilder source = new RichTextBuilder();
        source.push(Style.BOLD).append("A\uD83D\uDE00").pop(Style.BOLD)
                .push("line-ending", true).append('\n').pop("line-ending").append("B");
        RichText expected = source.toRichText();
        RichTextBuilder target = new RichTextBuilder();
        for (int i = 0; i < expected.length(); i++) {
            target.appendPreservingStyle(expected, i, i + 1);
        }
        RichText actual = target.toRichText();
        assertEquals(expected.toString(), actual.toString());
        for (int i = 0; i < expected.length(); i++) {
            assertEquals(expected.attributesAt(i), actual.attributesAt(i));
        }
    }

    @Test
    void emptySourcesAndRangesLeaveActiveAttributesIntact() {
        RichTextBuilder emptyBuilder = new RichTextBuilder();
        CharSequence[] inputs = {RichText.emptyText(), emptyBuilder, new RichSequence(RichText.emptyText()),
                emptyBuilder.toRichText().runs().getFirst(), "", new StringBuilder()};
        for (CharSequence input : inputs) {
            RichTextBuilder target = new RichTextBuilder();
            target.push(Style.BOLD).push("marker", 7).append("<");
            assertSame(target, target.appendPreservingStyle(input, 0, 0));
            target.append(">").pop("marker").pop(Style.BOLD).append("!");
            RichText actual = target.toRichText();
            assertEquals("<>!", actual.toString());
            for (int i = 0; i < 2; i++) {
                assertEquals(List.of(Style.BOLD), actual.stylesAt(i));
                assertEquals(7, actual.attributesAt(i).get("marker"));
            }
            assertEquals(Map.of(), actual.attributesAt(2));
        }
    }

    @Test
    void mergesRunStylesWithoutDuplicates() {
        RichTextBuilder source = new RichTextBuilder();
        source.push(Style.BOLD).push(Style.ITALIC).push("marker", "source").append("abcd");
        Run run = source.toRichText().runs().getFirst();
        RichTextBuilder target = new RichTextBuilder();
        target.push(Style.BOLD).push("marker", "target").append("<");
        target.appendPreservingStyle(run, 1, 3).append(">");
        target.pop("marker").pop(Style.BOLD);
        RichText actual = target.toRichText();
        assertEquals("<bc>", actual.toString());
        for (int i : new int[]{1, 2}) {
            assertEquals(List.of(Style.BOLD, Style.ITALIC), actual.stylesAt(i));
            assertEquals("source", actual.attributesAt(i).get("marker"));
        }
        for (int i : new int[]{0, 3}) {
            assertEquals(List.of(Style.BOLD), actual.stylesAt(i));
            assertEquals("target", actual.attributesAt(i).get("marker"));
        }
    }

    @Test
    void rejectsInvalidRanges() {
        RichTextBuilder source = createSource();
        RichText text = source.toRichText();
        Run run = text.runs().get(1);
        CharSequence[] inputs = {text, text.subSequence(2, 8), source, new RichSequence(text), run,
                RichText.emptyText(), "abc", new StringBuilder("abc"), null};
        for (CharSequence input : inputs) {
            int length = input == null ? 4 : input.length();
            for (int[] range : new int[][]{{-1, 0}, {2, 1}, {0, length + 1}, {-1, -1}, {length + 1, length + 1},
                    {Integer.MIN_VALUE, 0}, {0, Integer.MAX_VALUE}}) {
                RichTextBuilder target = new RichTextBuilder().push("marker", 7).append("unchanged");
                assertThrows(IndexOutOfBoundsException.class,
                        () -> target.appendPreservingStyle(input, range[0], range[1]),
                        () -> "invalid range [" + range[0] + ", " + range[1] + ") for " + input);
                assertEquals("unchanged", target.toString());
                target.append("!").pop("marker");
                assertEquals(7, target.toRichText().attributesAt(target.length() - 1).get("marker"));
            }
        }
    }

    private static RichTextBuilder createSource() {
        RichTextBuilder source = new RichTextBuilder();
        source.append("p").push(Style.BOLD).push(Style.COLOR, Color.RED).append("ab\n")
                .push(Style.ITALIC).push("tag", 123).append("CD\t").pop("tag").pop(Style.ITALIC)
                .pop(Style.COLOR).pop(Style.BOLD).append("ef")
                .push("newline", true).append('\n').pop("newline").append("q");
        return source;
    }

    private record RichSequence(RichText text) implements CharSequence, ToRichText {
        @Override
        public RichText toRichText() {
            return text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return text.toString().subSequence(start, end);
        }
    }
}