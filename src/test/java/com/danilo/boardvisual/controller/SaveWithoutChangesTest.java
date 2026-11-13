package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.persistence.BoardStorage;
import com.danilo.boardvisual.view.BoardView;
import com.danilo.boardvisual.view.MainWindow;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O {@code Ctrl+S} que não regrava o {@code board.json} quando nada mudou (DOCUMENTACAO.md, 3.9), com a janela do
 * app montada de verdade ({@code MainWindow} + {@code MainController} + {@code Stage}, sem exibir). Sem tela
 * (JavaFX indisponível), é pulado em vez de falhar.
 *
 * <p>O arquivo "intacto" é conferido pelos bytes <b>e</b> pela data de modificação: antes de cada salvar, a data é
 * recuada para o ano 2001 ({@link #backdate}); se o app regravasse, ela viraria a de agora. O seletor do "Salvar
 * como" é trocado ({@code setSaveAsDialog}): o nativo travaria o teste.
 */
class SaveWithoutChangesTest {

    private static final String CSS = SaveWithoutChangesTest.class
            .getResource("/com/danilo/boardvisual/styles/app.css").toExternalForm();
    private static final FileTime LONG_AGO = FileTime.fromMillis(1_000_000_000_000L); // 2001
    private static final String NOTICE = "Sem alterações para salvar.";
    private static final Color RED = Color.web("#d64545");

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
            return result.get(60, TimeUnit.SECONDS);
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

    private static final class Rig {
        final Stage stage = new Stage();
        final MainWindow window = new MainWindow();
        final MainController main;
        final BoardView view;
        final BoardStorage storage = new BoardStorage();
        /** Quantas vezes o "Salvar como" pediu o seletor, e o que o roteiro responde a ele (nulo = cancela). */
        int saveAsAsked;
        File saveAsAnswer;

        Rig() {
            main = new MainController(stage, window, url -> { });
            Scene scene = new Scene(window, 1200, 800);
            scene.getStylesheets().add(CSS);
            stage.setScene(scene);
            view = window.getBoardView();
            main.setSaveAsDialog(chooser -> {
                saveAsAsked++;
                return saveAsAnswer;
            });
            window.resize(1200, 800);
            window.applyCss();
            window.layout();
        }

        Board root() {
            return main.getNavigation().getRoot();
        }

        Card first() {
            return root().getCards().get(0);
        }

        /** Abre o save em {@code folder}, como o "Abrir" faz depois do seletor. */
        void open(Path folder) {
            main.openFile(folder.resolve(BoardStorage.BOARD_FILE));
        }
    }

    private static Card card(Board board, double x, double y, String text) {
        Card card = new Card(x, y);
        card.setText(text);
        board.addCard(card);
        return card;
    }

    /** Salva (como o app) um board com {@code build} em {@code dir/name} e devolve o {@code board.json}. */
    private static Path fixture(Path dir, String name, Consumer<Board> build) throws IOException {
        Board board = new Board(name);
        build.accept(board);
        Path folder = dir.resolve(name);
        new BoardStorage().save(board, folder);
        return folder.resolve(BoardStorage.BOARD_FILE);
    }

    /** Dois cards ligados por uma seta e um card com um board dentro (com um card e um neto). */
    private static void simpleBoard(Board board) {
        Card a = card(board, 100, 100, "Alfa");
        Card b = card(board, 400, 100, "Beta");
        board.connect(a, b).orElseThrow().setLabel("liga");
        Card holder = card(board, 100, 300, "Pai");
        holder.setChildBoard(new Board(""));
        Card inner = card(holder.getChildBoard(), 20, 20, "Filho");
        inner.setChildBoard(new Board(""));
        card(inner.getChildBoard(), 10, 10, "Neto");
    }

    /** Recua a data do arquivo e devolve os bytes dele, para conferir depois que nada mudou. */
    private static byte[] backdate(Path file) throws IOException {
        Files.setLastModifiedTime(file, LONG_AGO);
        return Files.readAllBytes(file);
    }

    private static void assertUntouched(Path file, byte[] bytes) throws IOException {
        assertArrayEquals(bytes, Files.readAllBytes(file), "os bytes do arquivo não mudaram");
        assertEquals(LONG_AGO, Files.getLastModifiedTime(file), "a data do arquivo não mudou (o app não regravou)");
    }

    private static void assertRewritten(Path file) throws IOException {
        assertNotEquals(LONG_AGO, Files.getLastModifiedTime(file), "o app regravou o arquivo (a data deixou de ser a recuada)");
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static void writePng(Path file) throws IOException {
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", file.toFile());
    }

    // ------------------------------------------------------------------ sem mudança: não grava

    @Test
    void savingAnOpenedBoardWithoutEditingLeavesTheFileUntouchedAndSaysSo(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            assertEquals("", r.window.getStatusMessage());

            r.window.getSaveItem().fire(); // o item de menu "Salvar" (Ctrl+S) chega ao mesmo save()

            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(file, bytes);
    }

    @Test
    void aFileWrittenByAnotherToolWithUnescapedCharactersIsLeftAsItWas(@TempDir Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("Mapa"));
        Path file = folder.resolve(BoardStorage.BOARD_FILE);
        // Uma ferramenta externa não escapa "=", "<" nem "&"; o Gson do app grava =, <, &.
        Files.writeString(file, """
                {
                    "version": 2,
                    "id": "b1",
                    "name": "Mapa",
                    "cards": [
                        {"id": "c1", "x": 10.0, "y": 20.0, "width": 200.0, "height": 120.0,
                         "text": "a = b <tag> & 'x'", "color": "#FFF1A8", "shape": "RECTANGLE"}
                    ],
                    "connections": []
                }
                """, StandardCharsets.UTF_8);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            assertNotEquals(new String(bytes, StandardCharsets.UTF_8), r.storage.serialize(r.root()),
                    "pré-condição: o que o app gravaria difere dos bytes do arquivo (senão o teste não prova nada)");

            r.main.save();

            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(file, bytes);
        assertTrue(read(file).contains("a = b <tag> & 'x'"), "o arquivo da outra ferramenta segue com o '=' sem escape");
    }

    @Test
    void movingTheViewSelectingAndChangingTheToolAreNotChanges(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());

            r.view.select(r.first());
            r.main.getViewFit().fitAll();
            r.view.resetView();
            r.main.save();

            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(file, bytes);
    }

    @Test
    void ifTheBoardJsonIsGoneTheSaveWritesItAgainInsteadOfSayingThereIsNothingToSave(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            try {
                Files.delete(file); // apagado ou levado embora por fora, com o board aberto e sem edição
            } catch (IOException e) {
                throw new AssertionError(e);
            }

            r.main.save();

            assertEquals("", r.window.getStatusMessage(), "gravou: não é o caso de 'sem alterações'");
        });
        assertTrue(Files.isRegularFile(file), "o Ctrl+S recriou o board.json");
        assertTrue(read(file).contains("Alfa"));
    }

    // ------------------------------------------------------------------ com mudança: grava, e só uma vez

    @Test
    void editingWritesAndASecondSaveWithoutAnotherEditDoesNot(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        backdate(file);
        byte[][] afterFirstSave = new byte[1][];
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            r.first().setText("Alfa editado");

            r.main.save();

            assertEquals("", r.window.getStatusMessage(), "gravar não mostra o aviso de 'sem alterações'");
            try {
                assertRewritten(file);
                assertTrue(read(file).contains("Alfa editado"));
                afterFirstSave[0] = backdate(file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }

            r.main.save(); // sem editar de novo

            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(file, afterFirstSave[0]);
    }

    @Test
    void everySaveAfterANewEditWritesAgain(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            try {
                for (String text : new String[]{"um", "dois", "tres"}) {
                    r.first().setText(text);
                    backdate(file);
                    r.main.save();
                    assertRewritten(file);
                    assertTrue(read(file).contains("\"" + text + "\""));
                }
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void undoingBackToTheSavedStateIsNotAChangeButGoingAwayFromItIs(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Card alfa = r.first();

            r.view.select(alfa);
            r.main.getLocks().toggleSelection(); // uma edição que entra no desfazer
            assertTrue(alfa.isLocked());
            r.main.undo(); // volta ao estado salvo
            assertFalse(alfa.isLocked());
            r.main.save();
            assertEquals(NOTICE, r.window.getStatusMessage(), "desfazer até o estado salvo: sem mudanças");
            try {
                assertUntouched(file, bytes);

                r.main.redo(); // de novo longe do estado salvo
                assertTrue(alfa.isLocked());
                r.main.save();
                assertRewritten(file);
                assertTrue(read(file).contains("\"locked\": true"));

                backdate(file);
                r.main.undo(); // agora desfazer é que se afasta do estado salvo (o cadeado está no arquivo)
                r.main.save();
                assertRewritten(file);
                assertFalse(read(file).contains("\"locked\""));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void aChangeInsideANestedBoardCounts(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Card holder = r.root().getCards().get(2);
            Card inner = holder.getChildBoard().getCards().get(0);
            Card grandchild = inner.getChildBoard().getCards().get(0);
            try {
                grandchild.setText("Neto editado"); // dois níveis abaixo, com a tela no board principal
                backdate(file);
                r.main.save();
                assertRewritten(file);
                assertTrue(read(file).contains("Neto editado"));

                r.main.getNavigation().enter(holder); // agora com a tela dentro do board filho
                inner.setText("Filho editado");
                backdate(file);
                r.main.save(); // salva sempre o board principal, com a árvore inteira
                assertRewritten(file);
                assertTrue(read(file).contains("Filho editado"));
                assertTrue(read(file).contains("Neto editado"));

                byte[] bytes = backdate(file);
                r.main.save(); // dentro do filho e sem editar
                assertEquals(NOTICE, r.window.getStatusMessage());
                assertUntouched(file, bytes);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ------------------------------------------------------------------ o que o app muda sozinho nos boards de dentro

    /** Um card pequeno demais para o texto, num board aninhado: o app o faz crescer quando o board aparece. */
    private static void tooSmallNestedBoard(Board board) {
        card(board, 100, 100, "Alfa");
        Card holder = card(board, 100, 300, "Pai");
        holder.setChildBoard(new Board(""));
        Card small = card(holder.getChildBoard(), 5, 5,
                "um texto bem comprido que não cabe em um card tão pequeno assim de jeito nenhum");
        small.setWidth(60);
        small.setHeight(30);
        small.setBaseWidth(60);
        small.setBaseHeight(30);
    }

    @Test
    void theAppsOwnResizeOfANestedBoardWhenItFirstAppearsIsNotAnEdit(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::tooSmallNestedBoard);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Card holder = r.root().getCards().get(1);
            Card small = holder.getChildBoard().getCards().get(0);
            assertEquals(30, small.getHeight(), "pré-condição: o card de dentro ainda não foi ajustado");

            r.main.getNavigation().enter(holder);
            assertTrue(small.getHeight() > 30, "pré-condição: ao aparecer, o app fez o card crescer sozinho");
            r.main.getNavigation().back();
            r.main.save();

            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(file, bytes);
    }

    @Test
    void anEditMadeBeforeLookingInsideStillCountsAndTheSaveKeepsTheAutomaticResizeToo(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::tooSmallNestedBoard);
        backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Card holder = r.root().getCards().get(1);
            r.first().setText("Alfa editado"); // editou ANTES de olhar o board de dentro

            r.main.getNavigation().enter(holder);
            r.main.getNavigation().back();
            r.main.save();

            assertEquals("", r.window.getStatusMessage());
            try {
                assertRewritten(file);
                assertTrue(read(file).contains("Alfa editado"));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void anEditMadeAfterLookingInsideCounts(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::tooSmallNestedBoard);
        backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Card holder = r.root().getCards().get(1);
            Card small = holder.getChildBoard().getCards().get(0);

            r.main.getNavigation().enter(holder); // o ajuste do app entra na linha de base...
            small.setText("texto novo"); // ...mas a edição do usuário, depois, não
            r.main.save();

            assertEquals("", r.window.getStatusMessage());
            try {
                assertRewritten(file);
                assertTrue(read(file).contains("texto novo"));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ------------------------------------------------------------------ o que continua gravando sempre

    @Test
    void saveAsAlwaysWritesEvenWithoutChangesAndTheCopyThenSavesNothingAgain(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        backdate(file);
        Path copy = dir.resolve("Copia");
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());

            // Na mesma pasta: grava de novo, mesmo sem nenhuma mudança.
            r.saveAsAnswer = file.getParent().toFile();
            r.main.saveAs();
            assertEquals(1, r.saveAsAsked);
            try {
                assertRewritten(file);

                // Numa pasta nova: cria o save.
                r.saveAsAnswer = copy.toFile();
                r.main.saveAs();
                assertEquals(2, r.saveAsAsked);
                assertTrue(Files.isRegularFile(copy.resolve(BoardStorage.BOARD_FILE)));

                // E o save recém-criado já é a linha de base: Ctrl+S sem editar não regrava a cópia.
                byte[] bytes = backdate(copy.resolve(BoardStorage.BOARD_FILE));
                r.main.save();
                assertEquals(2, r.saveAsAsked, "o Ctrl+S não pede seletor: já há pasta");
                assertEquals(NOTICE, r.window.getStatusMessage());
                assertUntouched(copy.resolve(BoardStorage.BOARD_FILE), bytes);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void aNeverSavedBoardGoesToSaveAsAsBefore(@TempDir Path dir) throws IOException {
        Path folder = dir.resolve("Novo");
        onFx(() -> {
            Rig r = new Rig(); // board novo, nunca salvo, sem nenhuma mudança

            r.main.save();
            assertEquals(1, r.saveAsAsked, "board nunca salvo: o Ctrl+S pede onde salvar, mesmo vazio");
            assertEquals("", r.window.getStatusMessage(), "e não diz 'sem alterações'");
            assertFalse(Files.exists(folder));

            r.saveAsAnswer = folder.toFile();
            r.main.save();
            assertEquals(2, r.saveAsAsked);
            assertTrue(Files.isRegularFile(folder.resolve(BoardStorage.BOARD_FILE)), "gravou na pasta escolhida");

            r.main.save(); // agora tem pasta e nada mudou
            assertEquals(2, r.saveAsAsked);
            assertEquals(NOTICE, r.window.getStatusMessage());
        });
    }

    @Test
    void anOldJsonKeepsGoingToSaveAsAndIsNeverOverwritten(@TempDir Path dir) throws IOException {
        Path legacy = dir.resolve("antigo.json");
        Files.writeString(legacy, """
                {"version": 1, "id": "b1", "name": "Velho",
                 "cards": [{"id": "c1", "x": 1.0, "y": 2.0, "width": 200.0, "height": 120.0,
                            "text": "velho", "color": "#FFFFFF", "shape": "RECTANGLE"}],
                 "connections": []}
                """, StandardCharsets.UTF_8);
        byte[] bytes = backdate(legacy);
        Path migrated = dir.resolve("Migrado");
        onFx(() -> {
            Rig r = new Rig();
            r.main.openFile(legacy);

            r.main.save(); // aberto e sem nenhuma mudança: mesmo assim cai no Salvar como
            assertEquals(1, r.saveAsAsked);
            assertEquals("", r.window.getStatusMessage());
            assertFalse(Files.exists(migrated));

            r.saveAsAnswer = migrated.toFile();
            r.main.save();
            assertEquals(2, r.saveAsAsked);
            assertTrue(Files.isRegularFile(migrated.resolve(BoardStorage.BOARD_FILE)), "migrou para pasta");

            r.main.save();
            assertEquals(2, r.saveAsAsked, "já virou pasta: o Ctrl+S não pede mais seletor");
            assertEquals(NOTICE, r.window.getStatusMessage());
        });
        assertUntouched(legacy, bytes);
    }

    @Test
    void aPendingImageMakesTheSaveWriteEvenWhenTheJsonIsTheSame(@TempDir Path dir) throws IOException {
        // O board.json já cita p.png, mas o arquivo não está em imagens/ (foi perdido); depois a imagem volta pelas
        // inseridas desde o último salvamento: o JSON é o mesmo, o que falta é copiar a imagem.
        Path file = fixture(dir, "Mapa", board -> board.addCard(Card.createImage("p.png", 10, 10, 100, 80)));
        backdate(file);
        Path folder = file.getParent();
        onFx(() -> {
            Rig r = new Rig();
            r.open(folder);
            try {
                writePng(r.main.getImages().newImagesDir().resolve("p.png"));
                assertTrue(r.main.getImages().hasPendingImages());

                r.main.save();

                assertEquals("", r.window.getStatusMessage());
                assertRewritten(file);
                assertTrue(Files.isRegularFile(folder.resolve("imagens").resolve("p.png")), "a imagem entrou em imagens/");
                assertFalse(r.main.getImages().hasPendingImages());

                byte[] bytes = backdate(file); // salvou: a imagem deixou de estar pendente
                r.main.save();
                assertEquals(NOTICE, r.window.getStatusMessage());
                assertUntouched(file, bytes);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void anEmptyWorkFolderIsNotAPendingImage(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        byte[] bytes = backdate(file);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            try {
                // A pasta de trabalho existe (como depois de qualquer salvamento ou de uma imagem inserida e já salva)...
                assertTrue(Files.isDirectory(r.main.getImages().newImagesDir()));
                assertNotEquals(null, r.main.getImages().pendingImagesDir());
                // ...mas vazia: nada pendente.
                assertFalse(r.main.getImages().hasPendingImages());
                r.main.save();
                assertEquals(NOTICE, r.window.getStatusMessage());
                assertUntouched(file, bytes);

                writePng(r.main.getImages().newImagesDir().resolve("x.png"));
                assertTrue(r.main.getImages().hasPendingImages());
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ------------------------------------------------------------------ o aviso

    @Test
    void theNoticeIsNeutralWhileTheOrdinaryWarningStaysRed(@TempDir Path dir) throws IOException {
        Path file = fixture(dir, "Mapa", SaveWithoutChangesTest::simpleBoard);
        onFx(() -> {
            Rig r = new Rig();
            r.open(file.getParent());
            Label label = (Label) r.window.getStatusBar().lookup(".status-message");

            r.window.showStatusMessage("Card travado não foi excluído.");
            r.window.applyCss();
            assertEquals(RED, label.getTextFill(), "o aviso comum continua vermelho");

            r.main.save();
            r.window.applyCss();
            assertEquals(NOTICE, label.getText());
            assertTrue(label.getStyleClass().contains("status-info"));
            assertNotEquals(RED, label.getTextFill(), "o aviso de 'sem alterações' não é vermelho");

            r.window.showStatusMessage("Card travado não foi excluído.");
            r.window.applyCss();
            assertFalse(label.getStyleClass().contains("status-info"));
            assertEquals(RED, label.getTextFill(), "o aviso comum seguinte volta ao vermelho");
        });
    }
}
