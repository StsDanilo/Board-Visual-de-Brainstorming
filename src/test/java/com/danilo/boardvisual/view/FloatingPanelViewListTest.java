package com.danilo.boardvisual.view;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.ListItem;
import com.danilo.boardvisual.model.PanelMode;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Os itens do painel em modo lista quebram de linha em vez de serem cortados na horizontal: o painel de verdade
 * ({@link FloatingPanelView}) montado numa cena com o {@code app.css}, sem exibir janela. Cada item é um
 * {@link TextArea} que quebra o texto; a altura da linha acompanha o texto (um Label invisível, com a mesma fonte e o
 * mesmo recuo, dá a medida). O item continua uma linha lógica: Enter vai para o campo de novo item e quebras de linha
 * coladas viram espaço. Sem tela (JavaFX indisponível), é pulado em vez de falhar.
 */
class FloatingPanelViewListTest {

    private static final String CSS = FloatingPanelViewListTest.class
            .getResource("/com/danilo/boardvisual/styles/app.css").toExternalForm();

    /** Um item de ~220 caracteres, que numa linha só ocupa bem mais que os 300 px do painel. */
    private static final String LONG = "Comprar o material para a apresentação de sexta-feira, conferir com o grupo quem leva o "
            + "projetor e os cabos, reservar a sala de reuniões com antecedência e avisar o professor do horário combinado "
            + "para os ensaios.";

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

    private static <T> T onFx(Callable<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable t) {
                result.completeExceptionally(t);
            }
        });
        try {
            return result.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void onFx(Runnable work) {
        onFx(() -> {
            work.run();
            return null;
        });
    }

    // ------------------------------------------------------------------ o cenário

    /** Um painel em modo lista numa cena, como o app o coloca (largura do CSS, altura que ele mesmo calcula). */
    private static final class Mounted {
        final Card card = new Card(0, 0);
        final FloatingPanelView panel;
        final StackPane root;
        final Scene scene;

        Mounted(boolean readOnly, String... items) {
            card.setText("Painel");
            card.setPanelMode(PanelMode.LIST);
            for (String item : items) {
                card.addListItem(item);
            }
            panel = new FloatingPanelView(card);
            panel.setReadOnly(readOnly);
            root = new StackPane(panel);
            root.setAlignment(Pos.TOP_LEFT);
            scene = new Scene(root, 600, 1200);
            scene.getStylesheets().add(CSS);
            layout();
        }

        /** O que os pulsos do JavaFX fazem: CSS, tamanho do painel e posicionamento. */
        void layout() {
            for (int i = 0; i < 3; i++) {
                root.applyCss();
                panel.autosize();
                root.layout();
            }
        }

        List<HBox> rows() {
            return panel.lookupAll(".card-panel-row").stream().map(HBox.class::cast).toList();
        }

        HBox row(int index) {
            return rows().get(index);
        }

        TextArea field(int index) {
            return (TextArea) row(index).lookup(".card-panel-item");
        }

        TextField newItemField() {
            return (TextField) panel.lookup(".card-panel-new-item");
        }

        ScrollPane scroll() {
            return (ScrollPane) panel.lookup(".card-panel-scroll");
        }
    }

    private static Bounds inScene(Node node) {
        return node.localToScene(node.getBoundsInLocal());
    }

    /** Recuo do texto dentro do campo (o ".content" do TextArea, que o app.css define). */
    private static Region content(TextArea field) {
        Region content = (Region) field.lookup(".content");
        assertNotNull(content, "o TextArea tem a área de texto (.content)");
        return content;
    }

    private static KeyEvent key(KeyCode code, boolean shift) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, false, false, false);
    }

    private static ScrollEvent wheel(Node target, double deltaY) {
        Bounds b = inScene(target);
        double x = b.getCenterX();
        double y = b.getCenterY();
        return new ScrollEvent(ScrollEvent.SCROLL, x, y, x, y, false, false, false, false, false, false, 0, deltaY, 0,
                deltaY, ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0,
                new PickResult(target, x, y));
    }

    // ------------------------------------------------------------------ a quebra de linha

    @Test
    void aLongItemWrapsAndItsRowGrowsInsteadOfBeingCutOnTheRight() {
        onFx(() -> {
            assertTrue(LONG.length() >= 200);
            Mounted m = new Mounted(false, "curto", LONG, "outro curto");
            double oneLine = m.row(0).getHeight();
            assertEquals(oneLine, m.row(2).getHeight(), 0.01, "itens curtos continuam de uma linha só");

            TextArea field = m.field(1);
            assertTrue(field.isWrapText(), "o campo quebra o texto");
            assertTrue(m.row(1).getHeight() > 3 * oneLine, "a linha do item longo cresce em altura");

            // a altura bate com a do texto quebrado na largura do campo, medido de fora do painel
            Region content = content(field);
            double horizontal = content.getInsets().getLeft() + content.getInsets().getRight();
            double vertical = content.getInsets().getTop() + content.getInsets().getBottom();
            Text measure = new Text(LONG);
            measure.setFont(field.getFont());
            measure.setBoundsType(TextBoundsType.LOGICAL_VERTICAL_CENTER);
            measure.setWrappingWidth(field.getWidth() - horizontal);
            assertEquals(measure.getLayoutBounds().getHeight() + vertical, field.getHeight(), 1.0,
                    "a linha tem a altura de todo o texto: nada fica cortado nem sobra espaço");

            // nada passa da borda do painel e a lista não tem rolagem horizontal
            assertTrue(inScene(field).getMaxX() <= inScene(m.panel).getMaxX(), "o campo cabe na largura do painel");
            ScrollPane scroll = m.scroll();
            assertTrue(scroll.getContent().getLayoutBounds().getWidth() <= scroll.getViewportBounds().getWidth() + 0.5,
                    "o conteúdo não é mais largo que a janela da lista");
            assertEquals(m.row(0).getHeight() + m.row(1).getHeight() + m.row(2).getHeight(), scroll.getHeight(), 1.0,
                    "a lista tem a altura das três linhas inteiras");
            assertFalse(verticalBar(scroll).isVisible(), "e não precisa de barra de rolagem");
        });
    }

    @Test
    void aLongWordWithoutSpacesAlsoStaysInsideThePanel() {
        onFx(() -> {
            String url = "https://exemplo.com.br/" + "a".repeat(150);
            Mounted m = new Mounted(false, "curto", url);
            assertTrue(m.row(1).getHeight() > 2 * m.row(0).getHeight(), "a palavra comprida quebra no meio");
            assertTrue(inScene(m.field(1)).getMaxX() <= inScene(m.panel).getMaxX());
            assertTrue(m.scroll().getContent().getLayoutBounds().getWidth()
                    <= m.scroll().getViewportBounds().getWidth() + 0.5);
        });
    }

    @Test
    void theRowGrowsAndShrinksAsTheTextChanges() {
        onFx(() -> {
            Mounted m = new Mounted(false, "curto", "outro");
            double oneLine = m.row(0).getHeight();
            double panelBefore = m.panel.getHeight();

            m.card.getListItems().get(0).setText(LONG); // vindo do modelo (por exemplo, ao desfazer)
            m.layout();
            double grown = m.row(0).getHeight();
            assertTrue(grown > 3 * oneLine);
            assertEquals(panelBefore + (grown - oneLine), m.panel.getHeight(), 1.0, "o painel cresce junto com a linha");
            assertEquals(oneLine, m.row(1).getHeight(), 0.01, "a outra linha não muda");

            m.field(0).setText("agora curto"); // digitado no campo
            m.layout();
            assertEquals(oneLine, m.row(0).getHeight(), 0.01, "a linha volta ao tamanho de uma linha");
            assertEquals(panelBefore, m.panel.getHeight(), 0.01, "e o painel também");

            m.field(0).setText(LONG.substring(0, 80)); // meio termo: duas ou três linhas
            m.layout();
            assertTrue(m.row(0).getHeight() > oneLine && m.row(0).getHeight() < grown);
        });
    }

    @Test
    void theHelperLabelThatMeasuresTheRowIsInvisibleAndHasTheSameTextAsTheItem() {
        onFx(() -> {
            Mounted m = new Mounted(false, LONG);
            Label sizer = (Label) m.row(0).lookup(".card-panel-item-sizer");
            assertNotNull(sizer);
            assertFalse(sizer.isVisible(), "o Label medidor não aparece (o texto seria desenhado duas vezes)");
            assertEquals(LONG, sizer.getText());
            m.field(0).setText("outro");
            assertEquals("outro", sizer.getText(), "e acompanha o que se digita");
        });
    }

    @Test
    void aShortItemKeepsTheSingleLineHeightEvenWhenEmpty() {
        onFx(() -> {
            Mounted m = new Mounted(false, "algo", "");
            assertEquals(m.row(0).getHeight(), m.row(1).getHeight(), 0.01, "item vazio também tem uma linha");
            assertTrue(m.row(1).getHeight() > 0);
        });
    }

    // ------------------------------------------------------------------ uma linha lógica

    @Test
    void enterInAnItemMovesFocusToTheNewItemFieldAndNeverInsertsALineBreak() {
        onFx(() -> {
            Mounted m = new Mounted(false, "primeiro", "segundo");
            TextArea field = m.field(0);
            for (boolean shift : new boolean[]{false, true}) {
                field.requestFocus();
                assertSame(field, m.scene.getFocusOwner(), "o cursor está no item");
                Event.fireEvent(field, key(KeyCode.ENTER, shift));
                assertEquals("primeiro", field.getText(), "Enter não mexe no texto do item (shift=" + shift + ")");
                assertEquals("primeiro", m.card.getListItems().get(0).getText());
                assertSame(m.newItemField(), m.scene.getFocusOwner(), "o foco foi para o campo de novo item");
            }
            m.layout();
            assertEquals(m.row(1).getHeight(), m.row(0).getHeight(), 0.01, "a linha continua de uma linha só");
        });
    }

    @Test
    void lineBreaksInPastedTextBecomeSpaces() {
        onFx(() -> {
            Mounted m = new Mounted(false, "XY", "referência de uma linha");
            TextArea field = m.field(0);
            field.positionCaret(1);
            field.replaceSelection("a\r\nb\nc d"); // o que "colar" faz
            assertEquals("Xa b c dY", field.getText(), "cada quebra vira um espaço");
            assertEquals("Xa b c dY", m.card.getListItems().get(0).getText(), "e é isso que o item guarda");
            assertEquals(1 + "a b c d".length(), field.getCaretPosition(), "o cursor fica depois do texto colado");

            field.selectAll();
            field.replaceSelection("linha 1\nlinha 2");
            assertEquals("linha 1 linha 2", field.getText());
            m.layout();
            assertEquals(m.row(1).getHeight(), m.row(0).getHeight(), 0.01, "a quebra colada não abre uma segunda linha");
        });
    }

    @Test
    void anItemWithLineBreaksFromAHandEditedFileShowsOnOneLineWithoutRewritingTheModel() {
        onFx(() -> {
            Mounted m = new Mounted(false, "um\ndois", "tres");
            assertEquals("um dois", m.field(0).getText(), "na tela, uma linha só");
            assertEquals("um\ndois", m.card.getListItems().get(0).getText(), "abrir o painel não regrava o item");
            assertEquals(m.row(1).getHeight(), m.row(0).getHeight(), 0.01);

            m.field(0).appendText("!"); // só ao editar é que o item passa a guardar o texto sem quebra
            assertEquals("um dois!", m.card.getListItems().get(0).getText());
        });
    }

    @Test
    void pastedLineBreaksInTheNewItemFieldBecomeSpacesToo() {
        onFx(() -> {
            Mounted m = new Mounted(false);
            m.newItemField().replaceSelection("primeira\nsegunda");
            assertEquals("primeira segunda", m.newItemField().getText(), "sem juntar as palavras");
        });
    }

    // ------------------------------------------------------------------ só leitura

    @Test
    void readOnlyPanelWrapsTheTextButCannotBeEditedOrFocused() {
        onFx(() -> {
            Mounted m = new Mounted(true, "curto", LONG);
            assertTrue(m.row(1).getHeight() > 3 * m.row(0).getHeight(), "no só leitura também quebra");
            TextArea field = m.field(1);
            assertTrue(field.isWrapText());
            assertFalse(field.isEditable());
            assertFalse(field.isFocusTraversable(), "não recebe foco");
            assertNull(m.panel.lookup(".card-panel-remove"));
            assertNull(m.panel.lookup(".card-panel-new-item"));
            assertTrue(inScene(field).getMaxX() <= inScene(m.panel).getMaxX());

            Event.fireEvent(field, new KeyEvent(KeyEvent.KEY_TYPED, "x", "x", KeyCode.UNDEFINED, false, false, false, false));
            Event.fireEvent(field, key(KeyCode.ENTER, false));
            Event.fireEvent(field, key(KeyCode.BACK_SPACE, false));
            assertEquals(LONG, field.getText(), "nenhuma tecla muda o texto");
            assertEquals(LONG, m.card.getListItems().get(1).getText());

            m.panel.setReadOnly(false); // sai do só leitura: reconstrói o corpo, agora editável e ainda quebrando
            m.layout();
            assertTrue(m.field(1).isEditable());
            assertTrue(m.row(1).getHeight() > 3 * m.row(0).getHeight());
            assertNotNull(m.panel.lookup(".card-panel-remove"));
        });
    }

    // ------------------------------------------------------------------ muitos itens

    @Test
    void manyItemsStillScrollVerticallyAndTheWheelScrollsTheListWithoutReachingTheBoard() {
        onFx(() -> {
            String[] items = new String[20];
            for (int i = 0; i < items.length; i++) {
                items[i] = "Item curto " + (i + 1);
            }
            Mounted m = new Mounted(false, items);
            ScrollPane scroll = m.scroll();
            assertEquals(scroll.getMaxHeight(), scroll.getHeight(), 0.01, "a lista para na altura máxima do CSS");
            assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
            assertTrue(verticalBar(scroll).isVisible(), "e mostra a barra de rolagem vertical");
            assertEquals(0, scroll.getVvalue(), 0.0);

            AtomicInteger reachedBoard = new AtomicInteger();
            m.root.addEventHandler(ScrollEvent.ANY, e -> reachedBoard.incrementAndGet());
            Event.fireEvent(m.field(5), wheel(m.field(5), -120));
            assertTrue(scroll.getVvalue() > 0, "a roda do mouse rola a lista");
            assertEquals(0, reachedBoard.get(), "e não chega ao board (não dá zoom)");

            // sem nada para rolar a roda também fica no painel
            Mounted few = new Mounted(false, "um", "dois");
            few.root.addEventHandler(ScrollEvent.ANY, e -> reachedBoard.incrementAndGet());
            Event.fireEvent(few.field(0), wheel(few.field(0), -120));
            assertEquals(0, reachedBoard.get());
        });
    }

    @Test
    void longItemsMakeTheListScrollOnlyAfterTheSameMaximumHeight() {
        onFx(() -> {
            String[] longItems = new String[8];
            java.util.Arrays.fill(longItems, LONG);
            String[] shortItems = new String[30];
            java.util.Arrays.fill(shortItems, "curto");
            Mounted longList = new Mounted(false, longItems);
            Mounted shortList = new Mounted(false, shortItems);
            ScrollPane scroll = longList.scroll();
            assertEquals(scroll.getMaxHeight(), scroll.getHeight(), 0.01, "a lista não passa do limite por causa da quebra");
            assertTrue(verticalBar(scroll).isVisible(), "e rola na vertical");
            assertEquals(shortList.panel.getHeight(), longList.panel.getHeight(), 0.5,
                    "o painel de itens longos não fica mais alto que o cheio de itens curtos");
            assertTrue(scroll.getContent().getLayoutBounds().getWidth() <= scroll.getViewportBounds().getWidth() + 0.5,
                    "mesmo com a barra, nada passa da largura (sem rolagem horizontal)");
        });
    }

    /** A barra vertical da própria lista (e não a de dentro de um dos TextArea dos itens). */
    private static ScrollBar verticalBar(ScrollPane scroll) {
        for (Node n : scroll.getChildrenUnmodifiable()) {
            if (n instanceof ScrollBar bar && bar.getOrientation() == Orientation.VERTICAL) {
                return bar;
            }
        }
        throw new AssertionError("a lista não tem barra vertical");
    }

    // ------------------------------------------------------------------ modelo, remover e reconstruir

    @Test
    void theFieldAndTheItemFollowEachOtherInBothDirections() {
        onFx(() -> {
            Mounted m = new Mounted(false, "início");
            ListItem item = m.card.getListItems().get(0);

            item.setText("mudou no modelo");
            assertEquals("mudou no modelo", m.field(0).getText(), "modelo → tela");

            m.field(0).setText("digitado na tela");
            assertEquals("digitado na tela", item.getText(), "tela → modelo");

            m.field(0).positionCaret(m.field(0).getLength());
            m.field(0).replaceSelection(" e mais");
            assertEquals("digitado na tela e mais", item.getText());
        });
    }

    @Test
    void removingAnItemAndChangingTheModelRebuildTheRows() {
        onFx(() -> {
            Mounted m = new Mounted(false, "a", LONG, "c");
            m.panel.setOnRemoveItem(m.card::removeListItem);
            ((Button) m.row(0).lookup(".card-panel-remove")).fire();
            m.layout();
            assertEquals(List.of(LONG, "c"), m.card.getListItemTexts());
            assertEquals(2, m.rows().size());
            assertEquals(LONG, m.field(0).getText());
            assertTrue(m.row(0).getHeight() > 3 * m.row(1).getHeight(), "a linha que sobrou segue quebrando");

            // desfazer troca a lista inteira (outro tamanho): as linhas são refeitas
            m.card.setListItemTexts(List.of("x", "y", LONG, "w"));
            m.layout();
            assertEquals(4, m.rows().size());
            assertEquals("y", m.field(1).getText());
            assertTrue(m.row(2).getHeight() > 3 * m.row(0).getHeight());

            // e o tamanho igual só troca os textos, sem perder a ligação com o modelo
            m.card.setListItemTexts(List.of("1", "2", "3", "4"));
            m.layout();
            assertEquals(m.row(0).getHeight(), m.row(2).getHeight(), 0.01);
            m.field(3).setText("quarto");
            assertEquals(List.of("1", "2", "3", "quarto"), m.card.getListItemTexts());
        });
    }

    @Test
    void switchingTheModeAndComingBackRebuildsTheListWithWrapping() {
        onFx(() -> {
            Mounted m = new Mounted(false, "um", LONG);
            m.card.changePanelMode(PanelMode.TEXT);
            m.layout();
            assertNotNull(m.panel.lookup(".card-panel-detail"), "no modo texto aparece a caixa de texto");
            assertNull(m.panel.lookup(".card-panel-item"));

            m.card.changePanelMode(PanelMode.LIST);
            m.layout();
            assertEquals(0, m.rows().size());
            assertNotNull(m.panel.lookup(".card-panel-empty"), "lista vazia mostra o aviso");

            m.card.addListItem(LONG);
            m.card.addListItem("fim");
            m.layout();
            assertEquals(2, m.rows().size());
            assertTrue(m.row(0).getHeight() > 3 * m.row(1).getHeight());
            assertNull(m.panel.lookup(".card-panel-empty"));
        });
    }

    // ------------------------------------------------------------------ o visual da linha

    @Test
    void theBulletAndTheRemoveButtonSitAtTheTopOfTheFirstLine() {
        onFx(() -> {
            Mounted m = new Mounted(false, "curto", LONG);
            double oneLine = m.row(0).getHeight();
            HBox row = m.row(1);
            Label bullet = (Label) row.lookup(".card-panel-bullet");
            Button remove = (Button) row.lookup(".card-panel-remove");
            Text firstLine = (Text) m.field(1).lookup(".text");
            assertTrue(row.getHeight() > 3 * oneLine, "a linha do item longo é bem mais alta que uma linha");

            double bulletBaseline = bullet.localToScene(0, bullet.getBaselineOffset()).getY();
            double textBaseline = firstLine.localToScene(0, firstLine.getBaselineOffset()).getY();
            assertEquals(textBaseline, bulletBaseline, 1.0, "o marcador fica na linha de base da primeira linha");

            assertEquals(0, bullet.getLayoutY(), 0.5, "o marcador fica no topo da linha");
            assertTrue(remove.getLayoutY() >= 0 && remove.getLayoutY() + remove.getHeight() <= oneLine + 0.5,
                    "o botão de remover cabe na altura da primeira linha (não fica no meio da linha alta)");

            // o texto começa depois do marcador e o botão fica à direita do texto
            assertTrue(inScene(m.field(1)).getMinX() >= inScene(bullet).getMaxX() - 0.5);
            assertTrue(inScene(remove).getMinX() >= inScene(m.field(1)).getMaxX() - 0.5);
        });
    }

    @Test
    void theFocusedItemKeepsTheHighlightBehindTheWholeWrappedText() {
        onFx(() -> {
            Mounted m = new Mounted(false, "curto", LONG);
            TextArea field = m.field(1);
            assertEquals(0, backgroundOpacity(field), 0.0, "sem foco o fundo do item é transparente");

            field.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
            m.root.applyCss();
            assertEquals(1, backgroundOpacity(field), 0.0, "com o cursor no item, o fundo realça");
            assertEquals(m.row(1).getHeight(), field.getHeight(), 0.5, "e cobre o texto todo, em todas as linhas");
        });
    }

    /** Opacidade do primeiro fundo do nó, depois do CSS (0 se não tem fundo). */
    private static double backgroundOpacity(Region region) {
        if (region.getBackground() == null || region.getBackground().getFills().isEmpty()) {
            return 0;
        }
        return ((Color) region.getBackground().getFills().get(0).getFill()).getOpacity();
    }

    @Test
    void theRemoveButtonStaysHiddenUntilTheMouseIsOverTheRow() {
        onFx(() -> {
            Mounted m = new Mounted(false, "um", LONG);
            Button remove = (Button) m.row(1).lookup(".card-panel-remove");
            assertEquals(0, remove.getOpacity(), 0.0, "invisível enquanto o mouse não passa");
            m.row(1).pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            m.root.applyCss();
            assertEquals(1, remove.getOpacity(), 0.0, "aparece ao passar o mouse na linha");
        });
    }

    // ------------------------------------------------------------------ o painel perto da borda

    @Test
    void thePanelStaysInsideTheViewWhenItGrowsNearTheBottomEdge() {
        onFx(() -> {
            Board board = new Board("principal");
            Card card = new Card("c1", 100, 330);
            card.setText("Painel");
            card.setPanelMode(PanelMode.LIST);
            card.addListItem("curto");
            board.addCard(card);
            BoardView view = new BoardView();
            view.setBoard(board);
            Scene scene = new Scene(view, 800, 500);
            scene.getStylesheets().add(CSS);
            view.resize(800, 500);
            FloatingPanelView panel = new FloatingPanelView(card);
            view.showPanel(panel, card);
            for (int i = 0; i < 3; i++) {
                view.applyCss();
                view.layout();
            }
            double before = panel.getHeight();
            assertEquals(330, panel.getLayoutY(), 1.0, "alinhado ao topo do card enquanto cabe");

            card.getListItems().get(0).setText(LONG);
            for (int i = 0; i < 3; i++) {
                view.applyCss();
                view.layout();
            }
            assertTrue(panel.getHeight() > before + 50, "o painel cresceu com a quebra");
            assertTrue(panel.getLayoutY() < 330, "e subiu para continuar na tela");
            assertTrue(panel.getLayoutY() >= 0, "sem passar do topo");
            assertTrue(panel.getLayoutY() + panel.getHeight() <= view.getHeight(), "sem passar da borda de baixo");
        });
    }
}
