package com.danilo.boardvisual.view;

import com.danilo.boardvisual.controller.ConnectionEditController;
import com.danilo.boardvisual.controller.EditHistory;
import com.danilo.boardvisual.export.PngExporter;
import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.CardShape;
import com.danilo.boardvisual.model.Connection;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Setas de e para seções desenhadas de verdade (JavaFX, CSS do app): em que camada ficam, como seguem a seção
 * quando ela se move ou muda de tamanho, como saem no PNG (por cima do fundo da seção e atrás dos cards) e que
 * dá para selecioná-las e excluí-las. Sem tela, é pulado em vez de falhar.
 */
class FrameConnectionViewTest {

    private static final String CSS = FrameConnectionViewTest.class
            .getResource("/com/danilo/boardvisual/styles/app.css").toExternalForm();

    @BeforeAll
    static void startJavaFx() {
        try {
            CompletableFuture<Void> started = new CompletableFuture<>();
            Platform.startup(() -> started.complete(null));
            started.get(10, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            // outro teste já iniciou o JavaFX nesta JVM
        } catch (Exception | Error e) {
            Assumptions.abort("JavaFX indisponível neste ambiente: " + e);
        }
        Platform.setImplicitExit(false);
    }

    private static Card frame(String title, double x, double y, double width, double height, String color) {
        Card frame = new Card(x, y);
        frame.setShape(CardShape.FRAME);
        frame.resize(width, height);
        frame.setText(title);
        frame.setColor(color);
        return frame;
    }

    private static BoardView show(Board board) {
        BoardView view = new BoardView();
        view.setBoard(board);
        Scene scene = new Scene(view, 1600, 900);
        scene.getStylesheets().add(CSS);
        view.applyCss();
        view.layout();
        return view;
    }

    @Test
    void anArrowToASectionIsDrawnAboveTheSectionsAndBelowTheCards() throws Exception {
        onFx(() -> {
            Board board = new Board("camadas");
            Card left = frame("Esquerda", 0, 0, 400, 300, "#FFD6D6");
            Card right = frame("Direita", 800, 0, 400, 300, "#D6E4FF");
            Card card = new Card(500, 100);
            board.addCard(card);
            board.addCard(left);
            board.addCard(right);
            Connection between = board.connect(left, right).orElseThrow();
            Connection toCard = board.connect(card, right).orElseThrow();
            BoardView view = show(board);

            Parent frameLayer = view.getCardView(left).orElseThrow().getParent();
            Parent connectionLayer = view.getConnectionView(between).orElseThrow().getParent();
            Parent cardLayer = view.getCardView(card).orElseThrow().getParent();
            assertSame(connectionLayer, view.getConnectionView(toCard).orElseThrow().getParent());
            assertSame(frameLayer, view.getCardView(right).orElseThrow().getParent());
            assertSame(frameLayer.getParent(), connectionLayer.getParent(), "as camadas são irmãs");
            assertSame(frameLayer.getParent(), cardLayer.getParent());
            List<Node> layers = frameLayer.getParent().getChildrenUnmodifiable();
            assertTrue(layers.indexOf(frameLayer) < layers.indexOf(connectionLayer),
                    "a seta fica por cima das seções");
            assertTrue(layers.indexOf(connectionLayer) < layers.indexOf(cardLayer),
                    "e atrás dos cards");
            return null;
        });
    }

    @Test
    void theEndsOfTheArrowFollowTheSectionWhenItIsMovedAndResized() throws Exception {
        onFx(() -> {
            Board board = new Board("seguir");
            Card section = frame("Tema", 0, 0, 400, 300, "#FFD6D6");
            Card far = new Card(950, 120); // 100 × 60 depois do resize; centro (1000, 150)
            far.resize(100, 60);
            board.addCard(far);
            board.addCard(section);
            Connection toSection = board.connect(far, section).orElseThrow();
            BoardView view = show(board);
            ConnectionView arrow = view.getConnectionView(toSection).orElseThrow();

            assertEquals(950, arrow.getHitLine().getStartX(), 1e-9, "borda do card");
            assertEquals(400, arrow.getHitLine().getEndX(), 1e-9, "borda da seção");

            section.setX(100); // mover a seção
            assertEquals(500, arrow.getHitLine().getEndX(), 1e-9);
            assertEquals(150, arrow.getHitLine().getEndY(), 1e-9);

            section.resize(600, 300); // redimensionar: a borda direita vai a 700
            assertEquals(700, arrow.getHitLine().getEndX(), 1e-9);

            section.setY(60); // descer a seção: o centro dela passa a y = 210
            assertTrue(arrow.getHitLine().getEndY() > 150, "a ponta acompanha o novo centro");
            return null;
        });
    }

    @Test
    void anArrowBetweenSectionsCanBeSelectedAndDeletedAndUndoBringsItBack() throws Exception {
        onFx(() -> {
            Board board = new Board("excluir");
            Card left = frame("Esquerda", 0, 0, 400, 300, "#FFD6D6");
            Card right = frame("Direita", 800, 0, 400, 300, "#D6E4FF");
            board.addCard(left);
            board.addCard(right);
            Connection arrow = board.connect(left, right).orElseThrow();
            arrow.setLabel("alimenta");
            BoardView view = show(board);
            EditHistory history = new EditHistory(() -> board);
            ConnectionEditController controller = new ConnectionEditController(view, history);

            view.selectConnection(arrow);
            assertTrue(controller.deleteSelected());
            assertTrue(board.getConnections().isEmpty());
            assertEquals(2, board.getCards().size(), "as seções ficam");

            history.undo();
            Connection back = board.findConnection(arrow.getId()).orElseThrow();
            assertEquals("alimenta", back.getLabel());
            assertTrue(view.getConnectionView(back).isPresent());
            return null;
        });
    }

    @Test
    void aSectionHighlightedAsArrowTargetHasNoGlowThatWouldStainItsFill() throws Exception {
        onFx(() -> {
            CardView section = new CardView(frame("Tema", 0, 0, 400, 300, "#FFE8CC"));
            CardView plain = new CardView(new Card(500, 0));
            Group root = new Group(section, plain);
            Scene scene = new Scene(root);
            scene.getStylesheets().add(CSS);
            section.setConnectionTarget(true);
            plain.setConnectionTarget(true);
            root.applyCss();
            root.layout();

            assertNotNull(plain.getBody().getEffect(), "card comum: brilho azul");
            assertNull(section.getBody().getEffect(),
                    "seção: sem brilho (ele atravessaria o fundo translúcido e mancharia a área inteira)");
            return null;
        });
    }

    @Test
    void theArrowIsDrawnOverTheFillOfASectionAndBehindACardInThePng(@TempDir Path folder) throws Exception {
        Board board = new Board("PNG");
        Card left = frame("A", 0, 0, 400, 300, "#FF0000");
        Card right = frame("B", 800, 0, 400, 300, "#FF0000");
        Card between = frame("Entre", 500, 50, 200, 200, "#0000FF"); // o fundo azul que a seta atravessa
        Card card = new Card(400, 120);
        card.resize(100, 60);
        card.setColor("#00FF00"); // cobre o começo da seta, perto da seção da esquerda
        board.addCard(card);
        board.addCard(left);
        board.addCard(right);
        board.addCard(between);
        board.connect(left, right).orElseThrow();
        Path file = folder.resolve("secoes-seta.png");

        onFx(() -> {
            BoardRenderer renderer = new BoardRenderer(List.of(CSS));
            new PngExporter((b, bounds, scale, bg) -> renderer.render(b, bounds, scale, false))
                    .export(board, file, PngExporter.Background.WHITE);
            return null;
        });

        PngExporter.Plan plan = PngExporter.plan(board);
        BufferedImage image = ImageIO.read(file.toFile());
        int overFill = rgb(image, plan, 600, 150);
        int r = (overFill >> 16) & 0xFF;
        int g = (overFill >> 8) & 0xFF;
        int b = overFill & 0xFF;
        assertTrue(Math.abs(r - b) < 25 && r > 110 && g > 110,
                String.format("a seta é cinza, sem o azul da seção por cima: %06X", overFill));
        assertEquals(0x00FF00, rgb(image, plan, 450, 150), "o card fica por cima da seta");
        int gap = rgb(image, plan, 760, 150);
        assertTrue(((gap >> 16) & 0xFF) > 110 && Math.abs(((gap >> 16) & 0xFF) - (gap & 0xFF)) < 25,
                String.format("a seta continua no vão entre a seção do meio e a da direita: %06X", gap));
    }

    private static int rgb(BufferedImage image, PngExporter.Plan plan, double x, double y) {
        int px = (int) ((x - plan.bounds().x()) * plan.pixelsPerUnit());
        int py = (int) ((y - plan.bounds().y()) * plan.pixelsPerUnit());
        return image.getRGB(px, py) & 0xFFFFFF;
    }

    private static <T> T onFx(Callable<T> task) throws Exception {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(task.call());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(30, TimeUnit.SECONDS);
    }
}
