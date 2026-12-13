package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.persistence.BoardStorage;
import com.danilo.boardvisual.view.BoardView;
import com.danilo.boardvisual.view.MainWindow;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Recarregar do disco" (DOCUMENTACAO.md, 3.9), com a janela do app montada de verdade, sem exibir. A mudança
 * "por fora" é feita como outra ferramenta faria: abre o {@code board.json}, muda e grava. A pergunta de descartar
 * e o aviso de erro são trocados: os diálogos de verdade travariam o teste.
 */
class ReloadFromDiskTest {

    private static final String CSS = ReloadFromDiskTest.class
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

    private static void onFx(Callable<Void> work) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                work.call();
                result.complete(null);
            } catch (Throwable t) {
                result.completeExceptionally(t);
            }
        });
        try {
            result.get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ o cenário

    private static final class Rig {
        final Stage stage = new Stage();
        final MainWindow window = new MainWindow();
        final MainController main;
        final BoardView view;
        final List<String> errors = new ArrayList<>();
        int discardAsked;
        boolean discardAnswer;
        File saveAsAnswer;

        Rig() {
            main = new MainController(stage, window, url -> { });
            Scene scene = new Scene(window, 1200, 800);
            scene.getStylesheets().add(CSS);
            stage.setScene(scene);
            view = window.getBoardView();
            main.setSaveAsDialog(chooser -> saveAsAnswer);
            main.setDiscardDialog(() -> {
                discardAsked++;
                return discardAnswer;
            });
            main.setErrorReporter((header, e) -> errors.add(header));
            window.resize(1200, 800);
            window.applyCss();
            window.layout();
        }

        Board root() {
            return main.getNavigation().getRoot();
        }

        Board current() {
            return main.getNavigation().getCurrent();
        }

        Card first() {
            return root().getCards().get(0);
        }

        void open(Path folder) {
            main.openFile(folder.resolve(BoardStorage.BOARD_FILE));
        }

        boolean canReload() {
            return !window.getReloadItem().isDisable();
        }
    }

    private static Card card(Board board, double x, double y, String text) {
        Card card = new Card(x, y);
        card.setText(text);
        board.addCard(card);
        return card;
    }

    /** "Alfa" e um card "Pai" com um board dentro ("Filho", que também tem um board com "Neto"). */
    private static Path fixture(Path dir) throws IOException {
        Board board = new Board("Mapa");
        card(board, 100, 100, "Alfa");
        Card holder = card(board, 100, 300, "Pai");
        holder.setChildBoard(new Board(""));
        Card inner = card(holder.getChildBoard(), 20, 20, "Filho");
        inner.setChildBoard(new Board(""));
        card(inner.getChildBoard(), 10, 10, "Neto");
        Path folder = dir.resolve("Mapa");
        new BoardStorage().save(board, folder);
        return folder;
    }

    /** Muda o save por fora do app. */
    private static void editOutside(Path folder, Consumer<Board> change) {
        try {
            BoardStorage storage = new BoardStorage();
            Board board = storage.load(folder).board();
            change.accept(board);
            storage.save(board, folder);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String content) {
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void setFirstText(Board board, String text) {
        board.getCards().get(0).setText(text);
    }

    private static Card holder(Board root) {
        return root.getCards().get(1);
    }

    private static Card inner(Board root) {
        return holder(root).getChildBoard().getCards().get(0);
    }

    // ------------------------------------------------------------------ o que muda por fora aparece

    @Test
    void showsWhatChangedOutsideAndStaysOnTheSameBoardWithTheSameViews(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            BoardView.ViewState rootView = new BoardView.ViewState(-40, -30, 1.25);
            r.view.setViewState(rootView);
            r.main.getNavigation().enter(holder(r.root()));
            BoardView.ViewState childView = new BoardView.ViewState(15, 25, 0.75);
            r.view.setViewState(childView);
            Board before = r.current();
            editOutside(folder, board -> {
                board.setName("Nome escrito no arquivo"); // vale o nome da pasta, como ao abrir
                inner(board).setText("Filho mudado por fora");
                card(board, 700, 100, "Novo por fora");
            });

            r.main.reload();

            assertNotSame(before, r.current());
            assertEquals(before.getId(), r.current().getId(), "continua no mesmo board");
            assertEquals("Filho mudado por fora", r.current().getCards().get(0).getText());
            assertTrue(r.view.getCardView(r.current().getCards().get(0)).isPresent(), "a tela mostra os cards novos");
            assertEquals(childView, r.view.getViewState());
            assertEquals(MainController.RELOADED, r.window.getStatusMessage());
            assertEquals(0, r.discardAsked, "sem alteração na tela, não pergunta nada");
            assertTrue(r.stage.getTitle().startsWith("Mapa"));
            assertEquals("Mapa", r.root().getName());

            assertTrue(r.main.getNavigation().back());
            assertEquals(3, r.root().getCards().size());
            assertEquals(rootView, r.view.getViewState());
            return null;
        });
    }

    @Test
    void theMenuItemAndCtrlRReloadToo(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            assertEquals(new KeyCodeCombination(KeyCode.R, KeyCombination.SHORTCUT_DOWN),
                    r.window.getReloadItem().getAccelerator());
            assertEquals("Arquivo", r.window.getReloadItem().getParentMenu().getText());

            editOutside(folder, board -> setFirstText(board, "pelo menu"));
            r.window.getReloadItem().fire();
            assertEquals("pelo menu", r.first().getText());

            editOutside(folder, board -> setFirstText(board, "pelo atalho"));
            Event.fireEvent(r.view, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.R,
                    false, true, false, false));
            assertEquals("pelo atalho", r.first().getText());
            return null;
        });
    }

    @Test
    void theNearestAncestorIsShownWhenTheBoardOnScreenWasRemovedOutside(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.main.getNavigation().enter(holder(r.root()));
            r.main.getNavigation().enter(inner(r.root()));
            String childId = holder(r.root()).getChildBoard().getId();
            editOutside(folder, board -> holder(board).getChildBoard().removeCard(inner(board)));

            r.main.reload();

            assertEquals(childId, r.current().getId());
            assertTrue(r.current().getCards().isEmpty());
            return null;
        });
    }

    // ------------------------------------------------------------------ alterações não salvas

    @Test
    void withUnsavedChangesItAsksAndCancelKeepsEverything(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        Path file = folder.resolve(BoardStorage.BOARD_FILE);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.first().setText("minha alteração");
            editOutside(folder, board -> setFirstText(board, "de fora"));
            byte[] outside = Files.readAllBytes(file);
            Board root = r.root();
            r.discardAnswer = false;

            r.main.reload();

            assertEquals(1, r.discardAsked);
            assertSame(root, r.root(), "cancelar não troca nada");
            assertEquals("minha alteração", r.first().getText());
            assertEquals("", r.window.getStatusMessage());
            assertArrayEquals(outside, Files.readAllBytes(file), "recarregar nunca grava");
            return null;
        });
    }

    @Test
    void confirmingDiscardsTheChangesAndTheUndoHistory(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        Path file = folder.resolve(BoardStorage.BOARD_FILE);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.view.select(r.first());
            r.main.getLocks().toggleSelection(); // uma edição que entra no desfazer
            assertFalse(r.window.getUndoItem().isDisable());
            editOutside(folder, board -> setFirstText(board, "de fora"));
            byte[] outside = Files.readAllBytes(file);
            r.discardAnswer = true;

            r.main.reload();

            assertEquals(1, r.discardAsked);
            assertEquals("de fora", r.first().getText());
            assertFalse(r.first().isLocked(), "o cadeado não salvo foi descartado");
            assertTrue(r.window.getUndoItem().isDisable(), "o desfazer era do board antigo");
            r.main.undo();
            assertEquals("de fora", r.first().getText());

            r.main.save(); // o que está na tela é o do disco: nada a salvar
            assertEquals(MainController.NOTHING_TO_SAVE, r.window.getStatusMessage());
            assertArrayEquals(outside, Files.readAllBytes(file));
            return null;
        });
    }

    @Test
    void aPendingImageCountsAsAnUnsavedChange(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png",
                    r.main.getImages().newImagesDir().resolve("x.png").toFile());
            r.discardAnswer = true;

            r.main.reload();

            assertEquals(1, r.discardAsked);
            assertFalse(r.main.getImages().hasPendingImages(), "a imagem inserida e não salva foi descartada");
            return null;
        });
    }

    @Test
    void anImageOnlyTheOldUndoHistoryUsedIsCleanedAtTheNextSave(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        Path image = Files.createDirectories(folder.resolve("imagens")).resolve("p.png");
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", image.toFile());
        editOutside(folder, board -> board.addCard(Card.createImage("p.png", 600, 100, 100, 80)));
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.view.select(r.first());
            r.main.getLocks().toggleSelection(); // a foto do desfazer cita a imagem
            editOutside(folder, board -> board.removeCard(board.getCards().get(2)));
            r.discardAnswer = true;

            r.main.reload();
            r.first().setText("outra edição");
            r.main.save();

            assertFalse(Files.exists(image), "o histórico do board antigo não segura mais a imagem");
            return null;
        });
    }

    // ------------------------------------------------------------------ arquivo que não abre

    @Test
    void aBrokenOrMissingFileShowsTheErrorAndKeepsTheBoardOnScreen(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        Path file = folder.resolve(BoardStorage.BOARD_FILE);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.view.select(r.first());
            r.main.getLocks().toggleSelection();
            r.discardAnswer = true;
            Board root = r.root();

            write(file, "{ pela metade");
            r.main.reload();
            assertEquals(1, r.errors.size());
            assertSame(root, r.root());
            assertFalse(r.window.getUndoItem().isDisable(), "o desfazer continua");

            Files.delete(file);
            r.main.reload();
            assertEquals(2, r.errors.size());
            assertSame(root, r.root());
            assertEquals("", r.window.getStatusMessage());
            return null;
        });
    }

    // ------------------------------------------------------------------ quando há o que recarregar

    @Test
    void onlyABoardThatCameFromAFileCanBeReloaded(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("Novo");
        onFx(() -> {
            Rig r = new Rig();
            assertFalse(r.canReload(), "board nunca salvo: item desabilitado");
            Board root = r.root();
            r.main.reload();
            assertSame(root, r.root());
            assertEquals(0, r.discardAsked);

            r.saveAsAnswer = target.toFile();
            r.main.saveAs();
            assertTrue(r.canReload(), "salvo pela primeira vez: já dá para recarregar");

            r.main.newBoard();
            assertFalse(r.canReload());
            return null;
        });
    }

    @Test
    void duringThePresentationTheReloadDoesNothing(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.main.getPresentation().start();
            Board root = r.root();
            editOutside(folder, board -> setFirstText(board, "de fora"));

            assertFalse(r.canReload());
            r.window.getReloadItem().fire();

            assertSame(root, r.root());
            r.main.getPresentation().stop();
            assertTrue(r.canReload());
            return null;
        });
    }

    @Test
    void anOldJsonCanBeReloadedAndStaysAnOldJson(@TempDir Path dir) throws IOException {
        Path legacy = dir.resolve("antigo.json");
        String version1 = """
                {"version": 1, "id": "b1", "name": "Velho",
                 "cards": [{"id": "c1", "x": 1.0, "y": 2.0, "width": 200.0, "height": 120.0,
                            "text": "TEXTO", "color": "#FFFFFF", "shape": "RECTANGLE"}],
                 "connections": []}
                """;
        write(legacy, version1.replace("TEXTO", "antes"));
        onFx(() -> {
            Rig r = new Rig();
            r.main.openFile(legacy);
            assertTrue(r.canReload());
            write(legacy, version1.replace("TEXTO", "depois"));

            r.main.reload();

            assertEquals("depois", r.first().getText());
            assertTrue(r.stage.getTitle().startsWith("antigo.json"));
            assertTrue(r.canReload());
            assertFalse(Files.exists(dir.resolve("antigo")), "recarregar não cria a pasta do save");
            return null;
        });
    }
}
