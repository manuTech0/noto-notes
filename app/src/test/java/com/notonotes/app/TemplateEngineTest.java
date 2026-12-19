package com.notonotes.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class TemplateEngineTest {
    @Test
    public void evaluatesAssignmentsAndExpressions() {
        String source = "price = 10000\nqty = 3\nTotal: {{ price * qty }}";
        assertEquals("price = 10.000\nqty = 3\nTotal: 30.000", new TemplateEngine().render(source));
    }

    @Test
    public void leavesLiteralDollarAmountsUntouched() {
        assertEquals("Harga $100.", new TemplateEngine().render("Harga $100."));
    }

    @Test
    public void rejectsDivisionByZero() {
        assertThrows(IllegalArgumentException.class, () -> new TemplateEngine().render("{{ 10 / 0 }}"));
    }

    @Test
    public void rendersDateAssignment() {
        assertEquals("2026-12-18 = Rapat", new TemplateEngine().render("date(2026-12-18) = \"Rapat\""));
        assertEquals("2026-12-18 = Rapat",
                new TemplateEngine().render("date(2026-12-18)            = \"Rapat\""));
        assertEquals("2026-12-18 14:30:45 = Rapat",
                new TemplateEngine().render("date(2026-12-18 14:30:45) = \"Rapat\""));
        assertEquals("2026-12-18 14:30:45 = Rapat",
                new TemplateEngine().render("date(       2026-12-18 14:30:45)            = \"Rapat\""));
    }

    @Test
    public void evaluatesPrecedenceParenthesesAndInlineExpressions() {
        TemplateEngine engine = new TemplateEngine();
        assertEquals("2 + 3 * 4 = 14", engine.render("2 + 3 * 4 = {{ 2 + 3 * 4 }}"));
        assertEquals("(2 + 3) * 4 = 20", engine.render("(2 + 3) * 4 = {{ (2 + 3) * 4 }}"));
        assertEquals("Nilai: 5", engine.render("Nilai: {{ 10 - 2 - 3 }}"));
        assertEquals("-7", engine.render("{{ -(3 + 4) }}"));
    }

    @Test
    public void keepsStateAcrossLinesBesideMarkdownText() {
        String source = "# Harga\nharga = 100\n**Total**: {{ harga * 2 }}";
        assertEquals("# Harga\nharga = 100\n**Total**: 200", new TemplateEngine().render(source));
    }

    @Test
    public void reportsDivisionByZeroOnTheFailingLine() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new TemplateEngine().render("ok\n{{ 10 / 0 }}"));
        assertEquals("Line 2: Division by zero", error.getMessage());
    }
}
