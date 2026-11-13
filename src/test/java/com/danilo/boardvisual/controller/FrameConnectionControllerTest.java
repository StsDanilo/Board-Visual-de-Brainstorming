package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.CardShape;
import com.danilo.boardvisual.model.Connection;
import com.danilo.boardvisual.model.ConnectionStyle;
import com.danilo.boardvisual.view.BoardView;
import com.danilo.boardvisual.view.CardView;
import com.danilo.boardvisual.view.Tool;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Setas de e para seções feitas com o mouse (roteiro de interface, sem janela): o {@link ConnectionController}
 * num {@link BoardView} de verdade, com o CSS do app e eventos de mouse do próprio JavaFX. O meio vazio de uma
 * seção não pega o clique, então a seta começa e termina pelo título (ou pela borda, ou pela alça).
 * Sem tela, é pulado em vez de falhar.
 */
class FrameConnectionControllerTest {

    private static final String CSS = FrameConnectionControllerTest.class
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

    /**
     * <pre>
     *   seção  (0,0)-(400,300)  com o card "dentro" no meio-esquerda
     *   card "fora" em (650,120)        seção2 (900,0)-(1300,300)
     *   grande (0,420)-(600,820)  com a seção "pequena" (100,500)-(300,650) dentro dela
     * </pre>
     * O estilo das setas novas é a ponta dupla (para se ver que vem da ferramenta Conexão).
     */
    private static final class Rig {
        final Board board = new Board("seções e setas");
        final EditHistory history = new EditHistory(() -> board);
        final ObjectProperty<Tool> tool = new SimpleObjectProperty<>();
        final BoardView view = new BoardView();
        final Card frame = frame("Tema", 0, 0, 400, 300);
        final Card frame2 = frame("Outro tema", 900, 0, 400, 300);
        final Card big = frame("Grande", 0, 420, 600, 400);
        final Card small = frame("Pequena", 100, 500, 200, 150);
        final Card inside = card("dentro", 100, 140);
        final Card out = card("fora", 650, 120);

        Rig(Tool initial) {
            for (Card card : new Card[] {frame, frame2, big, small, inside, out}) {
                board.addCard(card);
            }
            tool.set(initial);
            ConnectionController controller = new ConnectionController(
                    view, tool, new SimpleObjectProperty<>(ConnectionStyle.DOUBLE), history);
            view.setCardViewInitializer(controller::attach);
            view.setBoard(board);
            view.setActiveTool(initial);
            Scene scene = new Scene(view, 1600, 1000);
            scene.getStylesheets().add(CSS);
            view.applyCss();
            view.layout();
        }

        private static Card frame(String title, double x, double y, double width, double height) {
            Card frame = new Card(x, y);
            frame.setShape(CardShape.FRAME);
            frame.resize(width, height);
            frame.setText(title);
            return frame;
        }

        private static Card card(String text, double x, double y) {
            Card card = new Card(x, y);
            card.resize(100, 60);
            card.setText(text);
            return card;
        }

        CardView view(Card card) {
            return view.getCardView(card).orElseThrow();
        }

        /** Aperta no nó e devolve se a ferramenta consumiu o evento antes de ele chegar ao nó. */
        boolean press(Node target) {
            return fire(target, mouse(MouseEvent.MOUSE_PRESSED, target, center(target)));
        }

        void dragTo(Node target, Point2D scene) {
            Event.fireEvent(target, mouse(MouseEvent.MOUSE_DRAGGED, target, scene));
        }

        void release(Node target, Point2D scene) {
            Event.fireEvent(target, mouse(MouseEvent.MOUSE_RELEASED, target, scene));
        }

        /** O gesto inteiro: apertar em {@code from}, arrastar até {@code to} e soltar. */
        void drag(Node from, Point2D to) {
            press(from);
            dragTo(from, to);
            release(from, to);
        }
    }

    // ------------------------------------------------------------------ eventos

    private static Point2D center(Node node) {
        Bounds bounds = node.localToScene(node.getBoundsInLocal());
        return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    }

    private static MouseEvent mouse(EventType<MouseEvent> type, Node target, Point2D scene) {
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        return new MouseEvent(null, target, type, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
                MouseButton.PRIMARY, 1, false, false, false, false, down, false, false, false, false,
                type != MouseEvent.MOUSE_DRAGGED, new PickResult(target, scene.getX(), scene.getY()));
    }

    /**
     * Dispara o evento e devolve se foi consumido antes de chegar ao nó (o JavaFX consome uma cópia, por isso
     * a conta é feita com um filtro-sonda no próprio alvo, que só roda se ninguém consumiu antes).
     */
    @SuppressWarnings("unchecked")
    private static boolean fire(Node target, MouseEvent event) {
        boolean[] reached = {false};
        EventHandler<Event> probe = e -> reached[0] = true;
        EventType<Event> type = (EventType<Event>) (EventType<?>) event.getEventType();
        target.addEventFilter(type, probe);
        try {
            Event.fireEvent(target, event);
        } finally {
            target.removeEventFilter(type, probe);
        }
        return !reached[0];
    }

    private static boolean highlighted(CardView view) {
        return view.getPseudoClassStates().stream().anyMatch(p -> p.getPseudoClassName().equals("connection-target"));
    }

    // ------------------------------------------------------------------ ferramenta Conexão

    @Test
    void connectionToolDraggedFromACardToTheTitleOfASectionCreatesTheArrow() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView from = r.view(r.out);
            CardView section = r.view(r.frame);
            Point2D title = center(section.getFrameTitle());
            assertSame(section, r.view.cardViewAt(title.getX(), title.getY()).orElseThrow(), "o título pega o clique");

            assertTrue(r.press(from.getBody()), "a ferramenta consome o clique (o card não é arrastado)");
            r.dragTo(from.getBody(), title);
            assertTrue(highlighted(section), "a seção é destacada como destino");
            r.release(from.getBody(), title);

            assertFalse(highlighted(section), "o destaque some ao soltar");
            assertEquals(1, r.board.getConnections().size());
            Connection arrow = r.board.getConnections().get(0);
            assertSame(r.out, arrow.getSource());
            assertSame(r.frame, arrow.getTarget());
            assertEquals(ConnectionStyle.DOUBLE, arrow.getStyle(), "o estilo da ferramenta Conexão");
            assertTrue(r.view.getConnectionView(arrow).isPresent(), "e a seta aparece na tela");

            r.history.undo();
            assertTrue(r.board.getConnections().isEmpty(), "um passo no desfazer");
            r.history.redo();
            assertEquals(1, r.board.getConnections().size());
            return null;
        });
    }

    @Test
    void connectionToolDraggedFromTheTitleOfASectionToACardCreatesTheArrow() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView section = r.view(r.frame);
            CardView target = r.view(r.out);

            assertTrue(r.press(section.getFrameTitle()), "clicar no título começa a seta, não arrasta a seção");
            r.dragTo(section.getFrameTitle(), center(target.getBody()));
            assertTrue(highlighted(target));
            r.release(section.getFrameTitle(), center(target.getBody()));

            assertEquals(1, r.board.getConnections().size());
            Connection arrow = r.board.getConnections().get(0);
            assertSame(r.frame, arrow.getSource());
            assertSame(r.out, arrow.getTarget());
            assertEquals(0, r.frame.getX(), "a seção não se moveu");
            return null;
        });
    }

    @Test
    void connectionToolConnectsTwoSectionsByTheirTitles() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView first = r.view(r.frame);
            CardView second = r.view(r.frame2);

            r.drag(first.getFrameTitle(), center(second.getFrameTitle()));

            assertEquals(1, r.board.getConnections().size());
            assertSame(r.frame, r.board.getConnections().get(0).getSource());
            assertSame(r.frame2, r.board.getConnections().get(0).getTarget());

            // E a de volta: outra seta, uma por vez.
            r.drag(second.getFrameTitle(), center(first.getFrameTitle()));
            assertEquals(2, r.board.getConnections().size());
            return null;
        });
    }

    @Test
    void theBorderOfASectionAlsoStartsAndEndsAnArrow() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView section = r.view(r.frame2);
            // A borda de baixo, no meio: o anel invisível que pega o clique.
            Point2D bottomEdge = section.getBody().localToScene(r.frame2.getWidth() / 2, r.frame2.getHeight());
            assertSame(section, r.view.cardViewAt(bottomEdge.getX(), bottomEdge.getY()).orElseThrow(),
                    "a borda é da seção");

            r.drag(r.view(r.out).getBody(), bottomEdge);

            assertEquals(1, r.board.getConnections().size());
            assertSame(r.frame2, r.board.getConnections().get(0).getTarget());
            return null;
        });
    }

    @Test
    void releasingInTheEmptyMiddleOfASectionDoesNotConnect() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView section = r.view(r.frame2);
            Point2D middle = section.getBody().localToScene(200, 200);
            assertTrue(r.view.cardViewAt(middle.getX(), middle.getY()).isEmpty(), "o meio vazio não é da seção");

            r.drag(r.view(r.out).getBody(), middle);

            assertTrue(r.board.getConnections().isEmpty());
            assertFalse(r.history.canUndoProperty().get());
            return null;
        });
    }

    @Test
    void aSectionAndWhatIsInsideItCannotBeConnectedAndAreNotHighlighted() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView section = r.view(r.frame);
            CardView inside = r.view(r.inside);

            // card de dentro → a seção que o contém
            r.press(inside.getBody());
            r.dragTo(inside.getBody(), center(section.getFrameTitle()));
            assertFalse(highlighted(section), "destino recusado não é destacado");
            r.release(inside.getBody(), center(section.getFrameTitle()));
            // a seção → o card que ela contém
            r.press(section.getFrameTitle());
            r.dragTo(section.getFrameTitle(), center(inside.getBody()));
            assertFalse(highlighted(inside));
            r.release(section.getFrameTitle(), center(inside.getBody()));
            // seção grande → a seção pequena dentro dela, e o contrário
            CardView big = r.view(r.big);
            CardView small = r.view(r.small);
            r.drag(big.getFrameTitle(), center(small.getFrameTitle()));
            r.drag(small.getFrameTitle(), center(big.getFrameTitle()));

            assertTrue(r.board.getConnections().isEmpty());
            assertFalse(r.history.canUndoProperty().get(), "nenhum passo no desfazer");
            return null;
        });
    }

    @Test
    void aRepeatedGestureDoesNotCreateASecondArrowButTheOppositeOneIsAllowed() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.CONNECTION);
            CardView section = r.view(r.frame);
            CardView out = r.view(r.out);

            r.drag(out.getBody(), center(section.getFrameTitle()));
            r.drag(out.getBody(), center(section.getFrameTitle()));
            assertEquals(1, r.board.getConnections().size(), "repetida no mesmo sentido: não");

            r.drag(section.getFrameTitle(), center(out.getBody()));
            assertEquals(2, r.board.getConnections().size(), "o sentido contrário é outra seta");
            assertTrue(r.board.hasReverse(r.board.getConnections().get(0)));
            return null;
        });
    }

    // ------------------------------------------------------------------ ferramenta Selecionar: a alça

    @Test
    void selectToolHandleOfASectionIsVisibleAndStartsAnArrow() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.SELECT);
            CardView section = r.view(r.frame);
            Node handle = section.getConnectorHandle();

            assertTrue(r.view(r.out).getConnectorHandle().isVisible(), "referência: a alça de um card comum aparece");
            assertTrue(handle.isVisible(), "a alça da seção também (o CSS não a esconde mais)");
            assertTrue(r.press(handle), "apertar a alça começa a seta e consome o clique");
            r.dragTo(handle, center(r.view(r.out).getBody()));
            r.release(handle, center(r.view(r.out).getBody()));

            assertEquals(1, r.board.getConnections().size());
            assertSame(r.frame, r.board.getConnections().get(0).getSource());
            assertSame(r.out, r.board.getConnections().get(0).getTarget());
            return null;
        });
    }

    @Test
    void selectToolHandleOfACardCanEndOnASectionTitle() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.SELECT);

            r.drag(r.view(r.out).getConnectorHandle(), center(r.view(r.frame2).getFrameTitle()));

            assertEquals(1, r.board.getConnections().size());
            assertSame(r.out, r.board.getConnections().get(0).getSource());
            assertSame(r.frame2, r.board.getConnections().get(0).getTarget());
            return null;
        });
    }

    @Test
    void selectToolPressedOnTheSectionTitleIsLeftForSelectingAndDragging() throws Exception {
        onFx(() -> {
            Rig r = new Rig(Tool.SELECT);
            CardView section = r.view(r.frame);

            assertFalse(r.press(section.getFrameTitle()), "fora da alça, a ferramenta Selecionar não consome");
            r.release(section.getFrameTitle(), center(section.getFrameTitle()));

            assertTrue(r.board.getConnections().isEmpty());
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
