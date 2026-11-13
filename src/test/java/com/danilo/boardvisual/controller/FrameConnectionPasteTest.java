package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.CardShape;
import com.danilo.boardvisual.model.Connection;
import com.danilo.boardvisual.model.ConnectionStyle;
import com.danilo.boardvisual.view.BoardView;
import com.danilo.boardvisual.view.SelectionToolbarView;
import com.danilo.boardvisual.view.ToolBarView;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Copiar e colar seções com setas pelo {@link ClipboardController} de verdade (JavaFX, sem janela, com a área de
 * transferência e as pastas de imagens falsas): duas seções copiadas juntas levam a seta entre elas num só passo do
 * desfazer; a seta que ficou "dentro" de uma seção (o card foi arrastado para lá depois de ligado) não vai na colagem,
 * porque ao colar vale a regra de seta nova (3.23). Sem tela, é pulado em vez de falhar.
 */
class FrameConnectionPasteTest {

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

    private static final class NoSystem implements ClipboardController.SystemSide {
        @Override
        public boolean hasImage() {
            return false;
        }

        @Override
        public boolean putText(String text) {
            return true;
        }

        @Override
        public boolean pasteImage(Point2D center) {
            return false;
        }
    }

    private Board board;
    private BoardView view;
    private EditHistory history;
    private ClipboardController controller;

    private void setUp(Path root) {
        board = new Board("principal");
        view = new BoardView();
        view.setBoard(board);
        view.resize(1600, 900);
        new Scene(view, 1600, 900);
        history = new EditHistory(view::getBoard);
        SelectionActionsController actions = new SelectionActionsController(
                view, new ToolBarView(), new SelectionToolbarView(), history);
        ClipboardController.ImageSpace space = new ClipboardController.ImageSpace() {
            @Override
            public List<Path> searchDirs() {
                return List.of(root.resolve("save"));
            }

            @Override
            public Path newImagesDir() throws IOException {
                return Files.createDirectories(root.resolve("trabalho"));
            }
        };
        controller = new ClipboardController(view, history, actions, space, new NoSystem(),
                new CardContextMenuController(view));
    }

    private Card frame(String id, String title, double x, double y) {
        Card frame = new Card(id, x, y);
        frame.setShape(CardShape.FRAME);
        frame.resize(400, 300);
        frame.setText(title);
        board.addCard(frame);
        return frame;
    }

    private Card card(String id, double x, double y) {
        Card card = new Card(id, x, y);
        card.resize(100, 60);
        card.setText(id);
        board.addCard(card);
        return card;
    }

    @Test
    void twoSectionsCopiedTogetherPasteWithTheirArrowAsOneUndoStep(@TempDir Path root) throws Exception {
        onFx(() -> {
            setUp(root);
            Card left = frame("f1", "Pesquisa", 0, 0);
            Card right = frame("f2", "Resultado", 800, 0);
            Connection arrow = board.connect(left, right, ConnectionStyle.DASHED).orElseThrow();
            arrow.setLabel("alimenta");
            view.setSelection(List.of(left, right));

            assertTrue(controller.copy());
            assertTrue(controller.paste());

            assertEquals(4, board.getCards().size());
            assertEquals(2, board.getConnections().size(), "a seta entre as seções veio junto");
            Connection copy = board.getConnections().get(1);
            assertEquals("alimenta", copy.getLabel());
            assertEquals(ConnectionStyle.DASHED, copy.getStyle());
            assertTrue(copy.getSource().isFrame() && copy.getTarget().isFrame());
            assertFalse(copy.getSource() == left || copy.getTarget() == right, "é uma seta entre as seções novas");

            history.undo();
            assertEquals(2, board.getCards().size(), "um passo desfaz a colagem inteira");
            assertEquals(1, board.getConnections().size());
            history.redo();
            assertEquals(4, board.getCards().size());
            assertEquals(2, board.getConnections().size());
            assertEquals("alimenta", board.getConnections().get(1).getLabel());
            return null;
        });
    }

    @Test
    void anArrowThatIsInsideASectionIsLeftOutWhenPasting(@TempDir Path root) throws Exception {
        onFx(() -> {
            setUp(root);
            Card section = frame("f", "Tema", 500, 0);
            Card card = card("c", 100, 120);
            board.connect(card, section).orElseThrow();
            card.setX(650);
            card.setY(120); // arrastado para dentro da seção depois de ligado: a seta continua
            assertEquals(1, board.getConnections().size());
            view.setSelection(List.of(section, card));

            assertTrue(controller.copy());
            assertTrue(controller.paste());

            assertEquals(4, board.getCards().size(), "os cards colam");
            assertEquals(1, board.getConnections().size(),
                    "ao colar vale a regra de seta nova: a seta 'dentro' não é copiada");
            return null;
        });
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
