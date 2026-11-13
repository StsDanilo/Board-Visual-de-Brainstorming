package com.danilo.boardvisual.export;

import com.danilo.boardvisual.alignment.Box;
import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.CardShape;
import com.danilo.boardvisual.model.Connection;
import com.danilo.boardvisual.model.ConnectionGeometry;
import com.danilo.boardvisual.model.ConnectionStyle;
import com.danilo.boardvisual.view.FixedTextMetrics;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.PDFTextStripperByArea;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Setas de e para seções no SVG e no PDF (Java puro, sem JavaFX): o desenho vai da borda de uma seção à borda
 * da outra, na ordem de camadas da tela (seções, setas, textos das setas, cards), e o texto da seta no PDF fica
 * buscável no meio dela.
 */
class FrameConnectionExportTest {

    private static final String SVG = SvgExporter.SVG_NS;

    private final Board board = new Board("Seções ligadas");
    private final Card left = frame("Pesquisa", 0, 0);
    private final Card right = frame("Resultado", 800, 0);
    private final Card below = card("Dúvida", 150, 500);
    private final Connection between;
    private final Connection fromSection;

    FrameConnectionExportTest() {
        board.addCard(below);
        board.addCard(left);
        board.addCard(right);
        between = board.connect(left, right, ConnectionStyle.DOUBLE).orElseThrow();
        between.setLabel("alimenta");
        board.connect(below, left, ConnectionStyle.DASHED).orElseThrow().setLabel("parte de");
        fromSection = board.connect(right, below, ConnectionStyle.LINE).orElseThrow();
    }

    private static Card frame(String title, double x, double y) {
        Card frame = new Card(x, y);
        frame.setShape(CardShape.FRAME);
        frame.resize(400, 300);
        frame.setText(title);
        return frame;
    }

    private static Card card(String text, double x, double y) {
        Card card = new Card(x, y);
        card.setText(text);
        return card;
    }

    // ------------------------------------------------------------ SVG

    private Document svg() throws Exception {
        StringWriter out = new StringWriter();
        new SvgExporter(new FixedTextMetrics(), name -> null, id -> true)
                .write(board, "Teste", PngExporter.Background.WHITE, out);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(out.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static Element byId(Document document, String id) {
        NodeList all = document.getElementsByTagNameNS(SVG, "*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            if (id.equals(element.getAttribute("id"))) {
                return element;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element element) {
                result.add(element);
            }
        }
        return result;
    }

    @Test
    void theSvgDrawsEachArrowFromBorderToBorderOfTheSections() throws Exception {
        Document document = svg();
        Box bounds = SvgExporter.bounds(board);
        Element arrows = byId(document, "setas");
        assertNotNull(arrows);
        assertEquals(3, children(arrows).size(), "uma seta no SVG para cada seta do board");

        // seção → seção, ponta dupla: a linha termina na base de cada ponta (12 antes da borda)
        Element first = children(arrows).get(0);
        List<Element> parts = children(first);
        Element line = parts.get(0);
        assertEquals("line", line.getLocalName());
        ConnectionGeometry.Point[] expected = ConnectionGeometry.line(between);
        assertEquals(expected[0].x() - bounds.x(), Double.parseDouble(line.getAttribute("x1")), 1e-3);
        assertEquals(expected[0].y() - bounds.y(), Double.parseDouble(line.getAttribute("y1")), 1e-3);
        assertEquals(expected[1].x() - bounds.x(), Double.parseDouble(line.getAttribute("x2")), 1e-3);
        assertEquals(expected[1].y() - bounds.y(), Double.parseDouble(line.getAttribute("y2")), 1e-3);
        assertEquals(400 + ConnectionGeometry.ARROW_LENGTH, expected[0].x(), 1e-9, "base da ponta, na borda da seção");
        assertEquals(800 - ConnectionGeometry.ARROW_LENGTH, expected[1].x(), 1e-9);
        assertEquals(2, parts.stream().filter(part -> "polygon".equals(part.getLocalName())).count(),
                "as duas pontas da seta dupla");

        // card → seção, tracejada: uma ponta só, e a linha termina na borda da seção (menos a ponta)
        List<Element> dashed = children(children(arrows).get(1));
        assertTrue(dashed.get(0).hasAttribute("stroke-dasharray"));
        assertEquals(1, dashed.stream().filter(part -> "polygon".equals(part.getLocalName())).count());

        // seção → card, sem ponta: só a linha
        List<Element> plain = children(children(arrows).get(2));
        assertEquals(1, plain.size());
        ConnectionGeometry.Point[] fromRight = ConnectionGeometry.line(fromSection);
        assertEquals(fromRight[0].x() - bounds.x(), Double.parseDouble(plain.get(0).getAttribute("x1")), 1e-3);
    }

    @Test
    void theSvgKeepsTheLayerOrderSectionsArrowsLabelsCards() throws Exception {
        Document document = svg();
        Element root = document.getDocumentElement();
        List<String> order = new ArrayList<>();
        for (Element group : children(root)) {
            String id = group.getAttribute("id");
            if (List.of("secoes", "setas", "textos-das-setas", "cards").contains(id)) {
                order.add(id);
            }
        }
        assertEquals(List.of("secoes", "setas", "textos-das-setas", "cards"), order);
        assertEquals(2, children(byId(document, "secoes")).size(), "as duas seções");
        assertEquals(1, children(byId(document, "cards")).size(), "o card comum");
        assertEquals(2, children(byId(document, "textos-das-setas")).size(), "só as setas com texto");
    }

    // ------------------------------------------------------------ PDF

    @Test
    void theTextOfAnArrowBetweenSectionsIsSearchableInTheMiddleOfTheArrow() throws IOException {
        PdfExporter exporter = new PdfExporter((b, bounds, ppu) -> new BufferedImage(
                (int) Math.ceil(bounds.width() * ppu), (int) Math.ceil(bounds.height() * ppu),
                BufferedImage.TYPE_INT_RGB));
        try (PDDocument document = exporter.build(board)) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("alimenta"), "seção → seção: " + text);
            assertTrue(text.contains("parte de"), "card → seção: " + text);

            // O texto de "alimenta" fica entre as duas seções (a seta vai de x = 400 a x = 800, em y = 150).
            Box bounds = PdfExporter.contentBounds(board);
            PDFTextStripperByArea byArea = new PDFTextStripperByArea();
            float pageWidth = document.getPage(0).getMediaBox().getWidth();
            float scale = 1; // board pequeno: 1 ponto por unidade (como no teste do PDF das setas)
            float midX = (float) (600 - bounds.x()) * scale;
            float midY = (float) (150 - bounds.y()) * scale;
            byArea.addRegion("meio", new Rectangle2D.Float(
                    (pageWidth - (float) bounds.width()) / 2 + midX - 70,
                    PdfExporter.HEADER_HEIGHT + midY - 14, 140, 28));
            byArea.extractRegions(document.getPage(0));
            assertTrue(byArea.getTextForRegion("meio").contains("alimenta"),
                    "no meio da seta: '" + byArea.getTextForRegion("meio") + "'");
        }
    }
}
