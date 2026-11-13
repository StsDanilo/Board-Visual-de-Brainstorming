package com.danilo.boardvisual.persistence;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.Connection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link BoardStorage#serialize}: o texto que o salvar grava, e que o {@code Ctrl+S} compara com o de antes para
 * saber se algo mudou (o {@code MainController} guarda o texto de quando o board foi aberto ou salvo).
 */
class BoardStorageSerializeTest {

    private final BoardStorage storage = new BoardStorage();

    /** Um board com o que o JSON guarda de mais variado: setas com texto, link, cadeado e dois níveis de boards. */
    private static Board sample() {
        Board root = new Board("Raiz");
        Card a = card(root, 10, 20, "Alfa");
        Card b = card(root, 300, 20, "Beta = 2");
        a.setLink("https://exemplo.com/a?x=1&y=2");
        b.setLocked(true);
        Connection arrow = root.connect(a, b).orElseThrow();
        arrow.setLabel("leva a <b>");
        Card holder = card(root, 10, 300, "Pai");
        holder.setChildBoard(new Board(""));
        Card inner = card(holder.getChildBoard(), 5, 5, "Filho");
        inner.setChildBoard(new Board(""));
        card(inner.getChildBoard(), 1, 1, "Neto");
        return root;
    }

    private static Card card(Board board, double x, double y, String text) {
        Card card = new Card(x, y);
        card.setText(text);
        board.addCard(card);
        return card;
    }

    @Test
    void serializeIsExactlyTheTextSaveWritesToTheFile(@TempDir Path dir) throws IOException {
        Board board = sample();
        Path folder = dir.resolve("Raiz");

        storage.save(board, folder);

        assertEquals(storage.serialize(board), Files.readString(folder.resolve(BoardStorage.BOARD_FILE), StandardCharsets.UTF_8),
                "o salvar grava o mesmo texto que o serialize devolve (por isso comparar os dois vale como 'mudou?')");
    }

    @Test
    void serializeDoesNotWriteAnything(@TempDir Path dir) {
        Path folder = dir.resolve("Nunca");

        storage.serialize(sample());

        assertFalse(Files.exists(folder));
        assertEquals(0, dir.toFile().list().length, "nada foi criado em disco");
    }

    @Test
    void sameContentGivesTheSameTextAndAnyChangeGivesAnotherOne() {
        String baseline = storage.serialize(sample());
        // sample() tem ids novos a cada chamada; a comparação é sempre com o MESMO board
        Board board = sample();
        String before = storage.serialize(board);
        assertEquals(before, storage.serialize(board), "serializar de novo, sem mexer, dá o mesmo texto");
        assertNotEquals(baseline, before, "outro board (ids novos) dá outro texto");

        for (Consumer<Board> edit : java.util.List.<Consumer<Board>>of(
                b -> b.getCards().get(0).setText("Alfa!"),
                b -> b.getCards().get(0).setX(11),
                b -> b.getCards().get(1).setLocked(false),
                b -> b.getConnections().get(0).setLabel("outro texto"),
                b -> b.getCards().get(0).setLink(null),
                b -> b.removeCard(b.getCards().get(1)),
                b -> b.getCards().get(2).getChildBoard().getCards().get(0).setText("Filho!"),
                b -> b.getCards().get(2).getChildBoard().getCards().get(0).getChildBoard().getCards().get(0).setText("Neto!"),
                b -> card(b.getCards().get(2).getChildBoard(), 50, 50, "Novo no filho"))) {
            Board changed = sample();
            String original = storage.serialize(changed);
            edit.accept(changed);
            assertNotEquals(original, storage.serialize(changed));
        }
    }

    @Test
    void aFileWrittenByAnotherToolWithUnescapedCharactersSerializesLikeTheAppWouldWriteIt(@TempDir Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("Mapa"));
        Path file = folder.resolve(BoardStorage.BOARD_FILE);
        // Como uma ferramenta externa escreve: "=", "<", ">", "&" e "'" sem escape (o Gson do app escreve = etc.).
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

        Board loaded = storage.load(file).board();
        String text = storage.serialize(loaded);

        assertTrue(text.contains("\\u003d"), "o app escapa o '=' ao gravar: " + text);
        assertFalse(text.contains("a = b"));
        assertNotEquals(Files.readString(file, StandardCharsets.UTF_8), text,
                "os bytes do arquivo e o que o app gravaria diferem; por isso o salvar compara o conteúdo, não os bytes");

        // E o texto é estável: gravar, abrir e serializar de novo dá o mesmo texto.
        Path again = dir.resolve("Outra");
        storage.save(loaded, again);
        assertEquals(text, storage.serialize(storage.load(again.resolve(BoardStorage.BOARD_FILE)).board()));
    }
}
