package com.danilo.boardvisual.export;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.PanelMode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Um item comprido de um painel em modo lista, na página de detalhes do PDF: o texto quebra em várias linhas
 * dentro da página (como o painel da tela), sem perder nada e com um marcador só por item.
 */
class PanelListPdfTest {

    private static final String LONG = "Comprar o material para a apresentação de sexta-feira, conferir com o grupo quem leva o "
            + "projetor e os cabos, reservar a sala de reuniões com antecedência e avisar o professor do horário combinado "
            + "para os ensaios.";

    private final PdfExporter exporter = new PdfExporter((board, bounds, ppu) ->
            new BufferedImage((int) Math.ceil(bounds.width() * ppu), (int) Math.ceil(bounds.height() * ppu),
                    BufferedImage.TYPE_INT_RGB));

    private String detailsPageOf(String... items) throws IOException {
        Board board = new Board("Principal");
        Card tasks = new Card(0, 0);
        tasks.setText("Tarefas");
        tasks.setPanelMode(PanelMode.LIST);
        tasks.setListItemTexts(List.of(items));
        board.addCard(tasks);
        try (PDDocument document = exporter.build(board)) {
            assertEquals(2, document.getNumberOfPages(), "o board e a página de detalhes do painel");
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(2);
            stripper.setEndPage(2);
            return stripper.getText(document);
        }
    }

    @Test
    void aLongItemWrapsOverSeveralLinesInsideThePage() throws IOException {
        assertTrue(LONG.length() >= 200);
        String text = detailsPageOf("curto", LONG, "fim");

        List<String> lines = Arrays.stream(text.split("\\R")).map(String::strip).filter(l -> !l.isEmpty()).toList();
        // as linhas da página que são pedaços do item longo (sem o marcador)
        List<String> itemLines = lines.stream().map(l -> l.replace("•", "").strip())
                .filter(l -> l.length() > 10 && LONG.contains(l)).toList();
        assertTrue(itemLines.size() >= 3, "o item longo ocupa várias linhas: " + lines);
        for (String line : itemLines) {
            float width = PdfText.width(PdfText.REGULAR, 11, line);
            assertTrue(width < PDRectangle.A4.getWidth(), "a linha cabe na largura da página: " + line);
        }
    }

    @Test
    void nothingIsLostAndEachItemHasOneBulletOnly() throws IOException {
        String text = detailsPageOf("curto", LONG, "fim");
        String flat = text.replaceAll("\\s+", " ");
        assertTrue(flat.contains(LONG), "o texto inteiro do item está na página: " + flat);
        assertEquals(3, text.chars().filter(c -> c == '•').count(), "um marcador por item, não por linha");
    }

    /**
     * Para cada linha da página: o texto e a posição (x) do marcador e do primeiro caractere depois dele. (O
     * {@code PDFTextStripper} entrega o texto palavra por palavra; as linhas se juntam no fim de cada uma.)
     */
    private static final class LineStarts extends PDFTextStripper {
        final List<String> texts = new ArrayList<>();
        final List<Float> bulletX = new ArrayList<>();
        final List<Float> textX = new ArrayList<>();
        private final StringBuilder line = new StringBuilder();
        private float bullet = Float.NaN;
        private float start = Float.NaN;

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            for (TextPosition position : positions) {
                String unicode = position.getUnicode();
                if (unicode.equals("•")) {
                    bullet = position.getXDirAdj();
                } else if (!unicode.isBlank() && Float.isNaN(start)) {
                    start = position.getXDirAdj();
                }
            }
            line.append(text.replace("•", "")).append(' ');
            super.writeString(text, positions);
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            flush();
            super.writeLineSeparator();
        }

        @Override
        protected void endPage(org.apache.pdfbox.pdmodel.PDPage page) throws IOException {
            flush();
            super.endPage(page);
        }

        private void flush() {
            if (!line.toString().isBlank()) {
                texts.add(line.toString().strip());
                bulletX.add(bullet);
                textX.add(start);
            }
            line.setLength(0);
            bullet = Float.NaN;
            start = Float.NaN;
        }
    }

    @Test
    void theLinesAfterTheFirstStartAtTheSameIndentAsTheTextRightAfterTheBullet() throws IOException {
        Board board = new Board("Principal");
        Card tasks = new Card(0, 0);
        tasks.setText("Tarefas");
        tasks.setPanelMode(PanelMode.LIST);
        tasks.setListItemTexts(List.of("curto", LONG));
        board.addCard(tasks);
        LineStarts starts = new LineStarts();
        try (PDDocument document = exporter.build(board)) {
            starts.setStartPage(2);
            starts.setEndPage(2);
            starts.getText(document);
        }

        List<Integer> itemLines = new ArrayList<>();
        for (int i = 0; i < starts.texts.size(); i++) {
            String line = starts.texts.get(i);
            if (line.length() > 10 && LONG.contains(line)) {
                itemLines.add(i);
            }
        }
        assertTrue(itemLines.size() >= 3, "o item longo ocupa várias linhas: " + starts.texts);
        float firstBullet = starts.bulletX.get(itemLines.get(0));
        for (int index : itemLines) {
            assertEquals(starts.textX.get(itemLines.get(0)), starts.textX.get(index), 0.5f,
                    "toda linha do item começa no mesmo x: " + starts.texts.get(index));
            assertTrue(starts.textX.get(index) > firstBullet + 3, "o texto começa depois do marcador: "
                    + starts.texts.get(index));
        }
    }
}
