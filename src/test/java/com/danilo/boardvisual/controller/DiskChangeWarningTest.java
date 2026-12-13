package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.persistence.BoardStorage;
import com.danilo.boardvisual.view.DiskChangeBanner;
import com.danilo.boardvisual.view.MainWindow;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O arquivo aberto mudado por fora (DOCUMENTACAO.md, 3.9): o {@code Ctrl+S} pergunta antes de gravar, e a faixa
 * "o arquivo mudou no disco" aparece ao voltar para a janela. Janela do app montada de verdade, sem exibir; a
 * pergunta do conflito é trocada (o diálogo travaria o teste) e a "volta para a janela" é feita por
 * {@code checkDiskChange} ou por uma propriedade de foco de mentira.
 */
class DiskChangeWarningTest {

    private static final String CSS = DiskChangeWarningTest.class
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
        /** Cada pergunta de conflito feita, com o "há alteração não salva?" dela. */
        final List<Boolean> conflicts = new ArrayList<>();
        MainController.Conflict answer = MainController.Conflict.CANCEL;
        int saveAsAsked;
        File saveAsAnswer;
        int discardAsked;

        Rig() {
            main = new MainController(stage, window, url -> { });
            Scene scene = new Scene(window, 1200, 800);
            scene.getStylesheets().add(CSS);
            stage.setScene(scene);
            main.setSaveAsDialog(chooser -> {
                saveAsAsked++;
                return saveAsAnswer;
            });
            main.setConflictDialog(unsaved -> {
                conflicts.add(unsaved);
                return answer;
            });
            main.setDiscardDialog(() -> {
                discardAsked++;
                return true;
            });
            window.resize(1200, 800);
            window.applyCss();
            window.layout();
        }

        Card first() {
            return main.getNavigation().getRoot().getCards().get(0);
        }

        void open(Path folder) {
            main.openFile(folder.resolve(BoardStorage.BOARD_FILE));
        }

        DiskChangeBanner banner() {
            return window.getDiskBanner();
        }

        boolean bannerShown() {
            return banner().isVisible();
        }
    }

    /** Um save com um card ("original"). */
    private static Path fixture(Path dir) throws IOException {
        Board board = new Board("Mapa");
        Card card = new Card(100, 100);
        card.setText("original");
        board.addCard(card);
        Path folder = dir.resolve("Mapa");
        new BoardStorage().save(board, folder);
        return folder;
    }

    private static Path json(Path folder) {
        return folder.resolve(BoardStorage.BOARD_FILE);
    }

    /** Muda o texto do card do save por fora do app. */
    private static void editOutside(Path folder, String text) {
        change(folder, board -> board.getCards().get(0).setText(text));
    }

    private static void change(Path folder, Consumer<Board> change) {
        try {
            BoardStorage storage = new BoardStorage();
            Board board = storage.load(folder).board();
            change.accept(board);
            storage.save(board, folder);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        return new String(bytes(file), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ salvar com o arquivo mudado por fora

    @Test
    void cancelKeepsBothTheFileAndTheScreen(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.first().setText("minha");
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));

            r.main.save();

            assertEquals(List.of(true), r.conflicts, "perguntou, e há alteração na tela");
            assertArrayEquals(outside, bytes(json(folder)), "cancelar não grava");
            assertEquals("minha", r.first().getText());

            r.main.save();
            assertEquals(2, r.conflicts.size(), "enquanto não resolver, pergunta de novo");
            return null;
        });
    }

    @Test
    void overwriteWritesTheScreenAndTheNextSaveDoesNotAsk(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.first().setText("minha");
            editOutside(folder, "de fora");
            r.answer = MainController.Conflict.OVERWRITE;

            r.main.save();

            assertTrue(read(json(folder)).contains("minha"));
            assertFalse(read(json(folder)).contains("de fora"));
            assertFalse(r.bannerShown());

            r.main.save();
            assertEquals(1, r.conflicts.size(), "o que o próprio app gravou não é mudança de fora");
            assertEquals(MainController.NOTHING_TO_SAVE, r.window.getStatusMessage());
            return null;
        });
    }

    @Test
    void reloadShowsTheDiskVersionWithoutAskingASecondTime(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.first().setText("minha");
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));
            r.answer = MainController.Conflict.RELOAD;

            r.main.save();

            assertEquals("de fora", r.first().getText());
            assertEquals(0, r.discardAsked, "a escolha já foi feita na pergunta do conflito");
            assertArrayEquals(outside, bytes(json(folder)));
            r.main.save();
            assertEquals(1, r.conflicts.size());
            assertEquals(MainController.NOTHING_TO_SAVE, r.window.getStatusMessage());
            return null;
        });
    }

    @Test
    void saveAsACopyKeepsTheTwoVersions(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        Path copy = dir.resolve("Minha cópia");
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.first().setText("minha");
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));
            r.answer = MainController.Conflict.SAVE_COPY;
            r.saveAsAnswer = copy.toFile();

            r.main.save();

            assertEquals(1, r.saveAsAsked);
            assertArrayEquals(outside, bytes(json(folder)), "o arquivo mudado por fora fica como está");
            assertTrue(read(json(copy)).contains("minha"));
            r.main.save();
            assertEquals(1, r.conflicts.size(), "agora o board aberto é a cópia, sem conflito");
            return null;
        });
    }

    @Test
    void asksEvenWithoutChangesOnScreenInsteadOfSayingThereIsNothingToSave(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));

            r.main.save();

            assertEquals(List.of(false), r.conflicts);
            assertEquals("", r.window.getStatusMessage());
            assertArrayEquals(outside, bytes(json(folder)));
            return null;
        });
    }

    @Test
    void saveAsOnTheSameFolderAsksToo(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));
            r.saveAsAnswer = folder.toFile();

            r.main.saveAs();

            assertEquals(1, r.conflicts.size());
            assertArrayEquals(outside, bytes(json(folder)));

            r.answer = MainController.Conflict.OVERWRITE;
            r.main.saveAs();
            assertTrue(read(json(folder)).contains("original"));
            return null;
        });
    }

    @Test
    void theSameContentWithAnotherDateIsNotAChange(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            Files.setLastModifiedTime(json(folder), FileTime.fromMillis(1_000_000_000_000L));

            r.main.checkDiskChange();
            r.main.save();

            assertFalse(r.bannerShown());
            assertTrue(r.conflicts.isEmpty());
            assertEquals(MainController.NOTHING_TO_SAVE, r.window.getStatusMessage());
            return null;
        });
    }

    @Test
    void aBoardSavedForTheFirstTimeIsWatchedToo(@TempDir Path dir) throws IOException {
        Path folder = dir.resolve("Novo");
        onFx(() -> {
            Rig r = new Rig();
            r.saveAsAnswer = folder.toFile();
            r.main.save(); // primeiro salvar: cria o arquivo
            r.main.checkDiskChange();
            assertFalse(r.bannerShown(), "o que o app acabou de gravar não é mudança de fora");
            change(folder, board -> board.addCard(new Card(10, 10)));

            r.main.checkDiskChange();
            r.main.save();

            assertTrue(r.bannerShown());
            assertEquals(1, r.conflicts.size());
            return null;
        });
    }

    // ------------------------------------------------------------------ a faixa

    @Test
    void comingBackToTheWindowShowsTheBannerAndItsReloadButtonReloads(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            SimpleBooleanProperty focused = new SimpleBooleanProperty(true);
            r.main.watchWindowFocus(focused);
            r.open(folder);
            assertFalse(r.bannerShown());
            assertFalse(r.banner().isManaged());

            editOutside(folder, "de fora");
            focused.set(false);
            assertFalse(r.bannerShown(), "sair da janela não confere: só a volta");
            focused.set(true);
            assertTrue(r.bannerShown());
            assertTrue(r.banner().isManaged());
            r.window.applyCss();
            r.window.layout();
            assertTrue(r.banner().getWidth() < 700 && r.banner().getHeight() < 80,
                    "uma faixa do tamanho do conteúdo, não uma camada sobre o canvas: "
                            + r.banner().getWidth() + " x " + r.banner().getHeight());

            r.banner().getReloadButton().fire();

            assertEquals("de fora", r.first().getText());
            assertFalse(r.bannerShown());
            return null;
        });
    }

    @Test
    void ignoreHidesThatChangeOnlyAndSavingStillAsks(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            editOutside(folder, "primeira mudança");
            r.main.checkDiskChange();

            r.banner().getIgnoreButton().fire();
            assertFalse(r.bannerShown());
            r.main.checkDiskChange();
            assertFalse(r.bannerShown(), "a mesma mudança não volta a aparecer");
            assertEquals("original", r.first().getText());

            r.main.save();
            assertEquals(1, r.conflicts.size(), "ignorar só tira a faixa: o salvar continua perguntando");

            editOutside(folder, "segunda mudança");
            r.main.checkDiskChange();
            assertTrue(r.bannerShown(), "outra mudança aparece");
            return null;
        });
    }

    @Test
    void anIgnoredContentThatComesBackAfterASaveIsNewAgain(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            editOutside(folder, "de fora");
            byte[] outside = bytes(json(folder));
            r.main.checkDiskChange();
            r.banner().getIgnoreButton().fire();
            r.answer = MainController.Conflict.OVERWRITE;
            r.main.save();

            Files.write(json(folder), outside); // a outra ferramenta refaz a mesma mudança
            r.main.checkDiskChange();

            assertTrue(r.bannerShown(), "o que foi ignorado antes do salvar não vale depois dele");
            return null;
        });
    }

    @Test
    void theBannerLeavesWhenItNoLongerApplies(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        byte[] original = bytes(json(folder));
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);

            editOutside(folder, "de fora");
            r.main.checkDiskChange();
            Files.write(json(folder), original); // voltou a ser o que o app leu
            r.main.checkDiskChange();
            assertFalse(r.bannerShown());

            editOutside(folder, "de fora");
            r.main.checkDiskChange();
            Files.delete(json(folder)); // sumiu: o Ctrl+S recria
            r.main.checkDiskChange();
            assertFalse(r.bannerShown());
            r.main.save();
            assertTrue(r.conflicts.isEmpty());
            assertTrue(Files.isRegularFile(json(folder)));

            editOutside(folder, "de novo");
            r.main.checkDiskChange();
            r.answer = MainController.Conflict.OVERWRITE;
            r.main.save();
            assertFalse(r.bannerShown(), "sobrescrever resolve");

            editOutside(folder, "mais uma");
            r.main.checkDiskChange();
            r.open(folder);
            assertFalse(r.bannerShown(), "abrir de novo resolve");

            editOutside(folder, "outra");
            r.main.checkDiskChange();
            r.main.newBoard();
            assertFalse(r.bannerShown(), "outro board: a faixa do anterior sai");
            r.main.checkDiskChange();
            assertFalse(r.bannerShown());
            return null;
        });
    }

    @Test
    void duringThePresentationThereIsNoBannerAndItsButtonDoesNothing(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            r.main.getPresentation().start();
            editOutside(folder, "de fora");

            r.main.checkDiskChange();
            assertFalse(r.bannerShown());
            r.banner().getReloadButton().fire();
            assertEquals("original", r.first().getText());

            r.main.getPresentation().stop();
            r.main.checkDiskChange();
            assertTrue(r.bannerShown());
            r.main.getPresentation().start();
            assertFalse(r.bannerShown(), "entrar na apresentação esconde a faixa");
            r.main.getPresentation().stop();
            return null;
        });
    }

    @Test
    void anOldJsonShowsTheBannerAndIsStillNeverOverwritten(@TempDir Path dir) throws IOException {
        Path legacy = dir.resolve("antigo.json");
        String version1 = """
                {"version": 1, "id": "b1", "name": "Velho",
                 "cards": [{"id": "c1", "x": 1.0, "y": 2.0, "width": 200.0, "height": 120.0,
                            "text": "TEXTO", "color": "#FFFFFF", "shape": "RECTANGLE"}],
                 "connections": []}
                """;
        Files.writeString(legacy, version1.replace("TEXTO", "antes"), StandardCharsets.UTF_8);
        onFx(() -> {
            Rig r = new Rig();
            r.main.openFile(legacy);
            r.main.checkDiskChange();
            assertFalse(r.bannerShown());
            Files.writeString(legacy, version1.replace("TEXTO", "depois"), StandardCharsets.UTF_8);
            byte[] outside = bytes(legacy);

            r.main.checkDiskChange();
            assertTrue(r.bannerShown());
            r.main.save(); // sem pasta: vai para o "Salvar como", sem pergunta de conflito

            assertEquals(1, r.saveAsAsked);
            assertTrue(r.conflicts.isEmpty());
            assertArrayEquals(outside, bytes(legacy));
            return null;
        });
    }

    @Test
    void openingByTheFolderWatchesTheFileInsideIt(@TempDir Path dir) throws IOException {
        Path folder = fixture(dir);
        onFx(() -> {
            Rig r = new Rig();
            r.main.openFile(folder);

            r.main.save();
            assertTrue(r.conflicts.isEmpty());
            editOutside(folder, "de fora");
            r.main.save();
            assertEquals(1, r.conflicts.size());
            assertSame(r.main.getNavigation().getRoot(), r.main.getNavigation().getCurrent());
            return null;
        });
    }
}
