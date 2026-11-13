package com.danilo.boardvisual.persistence;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.model.CardShape;
import com.danilo.boardvisual.model.Connection;
import com.danilo.boardvisual.model.ConnectionStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Setas de e para seções no arquivo: o formato é o de sempre (sem campo novo e na versão 2). Ao abrir, toda
 * seta com uma seção volta, inclusive a que liga a seção a algo que está dentro dela (ligada antes de o card
 * ser arrastado para lá): a regra do "dentro" é só de quem cria a seta, e descartá-la perderia o dado.
 * Ao abrir valem só as regras básicas (cards existentes, sem repetida, sem seta para si mesmo).
 */
class FrameConnectionStorageTest {

    private final BoardStorage storage = new BoardStorage();

    private static Card frame(String id, String title, double x, double y) {
        Card frame = new Card(id, x, y);
        frame.setShape(CardShape.FRAME);
        frame.resize(400, 300);
        frame.setText(title);
        return frame;
    }

    @Test
    void arrowsToFromAndBetweenSectionsAreSavedAndOpened(@TempDir Path dir) throws IOException {
        Board board = new Board("Setas e seções");
        Card left = frame("f1", "Pesquisa", 0, 0);
        Card right = frame("f2", "Resultado", 800, 0);
        Card card = new Card("c", 300, 600);
        card.setText("fora");
        board.addCard(card);
        board.addCard(left);
        board.addCard(right);
        board.connect(left, right, ConnectionStyle.DOUBLE).orElseThrow().setLabel("alimenta");
        board.connect(card, left, ConnectionStyle.DASHED).orElseThrow().setLabel("parte de");
        board.connect(right, card, ConnectionStyle.LINE).orElseThrow();
        Path folder = dir.resolve("setas-secoes");

        storage.save(board, folder);
        String json = Files.readString(folder.resolve("board.json"), StandardCharsets.UTF_8);
        Board loaded = storage.load(folder).board();

        assertTrue(json.contains("\"version\": 2"), "sem mudar a versão: " + json);
        assertFalse(json.contains("frameId") || json.contains("sectionId"), "nenhum campo novo: " + json);
        assertEquals(3, loaded.getConnections().size());

        Connection first = loaded.getConnections().get(0);
        assertEquals("f1", first.getSource().getId());
        assertEquals("f2", first.getTarget().getId());
        assertEquals("alimenta", first.getLabel());
        assertEquals(ConnectionStyle.DOUBLE, first.getStyle());
        Connection second = loaded.getConnections().get(1);
        assertEquals("c", second.getSource().getId());
        assertEquals("f1", second.getTarget().getId());
        assertEquals("parte de", second.getLabel());
        assertEquals(ConnectionStyle.DASHED, second.getStyle());
        Connection third = loaded.getConnections().get(2);
        assertEquals("f2", third.getSource().getId());
        assertEquals("c", third.getTarget().getId());
        assertEquals(ConnectionStyle.LINE, third.getStyle());
        assertTrue(loaded.getCards().get(0).isFrame() && loaded.getCards().get(1).isFrame(), "seções continuam atrás");
    }

    @Test
    void aFileWrittenByHandWithArrowsToSectionsOpensThem(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(BoardStorage.BOARD_FILE);
        Files.writeString(file, """
                {"version": 2, "name": "Editado à mão", "cards": [
                  {"id": "f1", "x": 0, "y": 0, "width": 400, "height": 300, "text": "F1", "color": "#FFFFFF", "shape": "FRAME"},
                  {"id": "f2", "x": 800, "y": 0, "width": 400, "height": 300, "text": "F2", "color": "#FFFFFF", "shape": "FRAME"},
                  {"id": "a", "x": 100, "y": 600, "width": 200, "height": 120, "text": "a", "color": "#FFFFFF", "shape": "RECTANGLE"}
                ], "connections": [
                  {"id": "s1", "sourceId": "a", "targetId": "f1"},
                  {"id": "s2", "sourceId": "f1", "targetId": "f2", "label": "vai", "style": "DASHED"},
                  {"id": "s3", "sourceId": "f2", "targetId": "a"},
                  {"id": "s4", "sourceId": "a", "targetId": "f1"}
                ]}
                """, StandardCharsets.UTF_8);

        Board loaded = storage.load(file).board();

        assertEquals(List.of("s1", "s2", "s3"), loaded.getConnections().stream().map(Connection::getId).toList(),
                "a repetida (s4) é ignorada, como entre cards");
        assertEquals("vai", loaded.findConnection("s2").orElseThrow().getLabel());
        assertEquals(ConnectionStyle.DASHED, loaded.findConnection("s2").orElseThrow().getStyle());
    }

    @Test
    void anArrowBetweenASectionAndWhatIsInsideItIsKeptOnOpen(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(BoardStorage.BOARD_FILE);
        Files.writeString(file, """
                {"version": 2, "name": "Um dentro do outro", "cards": [
                  {"id": "f", "x": 0, "y": 0, "width": 400, "height": 300, "text": "F", "color": "#FFFFFF", "shape": "FRAME"},
                  {"id": "g", "x": 50, "y": 50, "width": 100, "height": 80, "text": "G", "color": "#FFFFFF", "shape": "FRAME"},
                  {"id": "a", "x": 200, "y": 120, "width": 100, "height": 60, "text": "dentro", "color": "#FFFFFF", "shape": "RECTANGLE"},
                  {"id": "b", "x": 900, "y": 120, "width": 100, "height": 60, "text": "fora", "color": "#FFFFFF", "shape": "RECTANGLE"}
                ], "connections": [
                  {"id": "s1", "sourceId": "a", "targetId": "f"},
                  {"id": "s2", "sourceId": "f", "targetId": "a", "label": "contém", "style": "DASHED"},
                  {"id": "s3", "sourceId": "f", "targetId": "g"},
                  {"id": "s4", "sourceId": "g", "targetId": "f"},
                  {"id": "s5", "sourceId": "b", "targetId": "f"},
                  {"id": "s6", "sourceId": "g", "targetId": "b"}
                ]}
                """, StandardCharsets.UTF_8);

        Board loaded = storage.load(file).board();

        assertEquals(List.of("s1", "s2", "s3", "s4", "s5", "s6"),
                loaded.getConnections().stream().map(Connection::getId).toList(),
                "todas abrem, inclusive as que ligam a seção a algo que está dentro dela");
        Connection withText = loaded.findConnection("s2").orElseThrow();
        assertEquals("contém", withText.getLabel());
        assertEquals(ConnectionStyle.DASHED, withText.getStyle());
    }

    @Test
    void onOpenTheBasicRulesStillApplyToArrowsInsideASection(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(BoardStorage.BOARD_FILE);
        Files.writeString(file, """
                {"version": 2, "name": "Regras básicas", "cards": [
                  {"id": "f", "x": 0, "y": 0, "width": 400, "height": 300, "text": "F", "color": "#FFFFFF", "shape": "FRAME"},
                  {"id": "a", "x": 200, "y": 120, "width": 100, "height": 60, "text": "dentro", "color": "#FFFFFF", "shape": "RECTANGLE"}
                ], "connections": [
                  {"id": "s1", "sourceId": "a", "targetId": "f"},
                  {"id": "s2", "sourceId": "a", "targetId": "f", "label": "repetida"},
                  {"id": "s3", "sourceId": "f", "targetId": "f"},
                  {"id": "s4", "sourceId": "a", "targetId": "nao-existe"},
                  {"id": "s5", "sourceId": "nao-existe", "targetId": "f"},
                  {"id": "s6", "sourceId": "f", "targetId": "a"}
                ]}
                """, StandardCharsets.UTF_8);

        Board loaded = storage.load(file).board();

        assertEquals(List.of("s1", "s6"), loaded.getConnections().stream().map(Connection::getId).toList(),
                "repetida no mesmo sentido, para si mesma e para card que não existe continuam ignoradas");
    }

    @Test
    void anArrowThatEndedUpInsideASectionIsSavedAndOpenedAgain(@TempDir Path dir) throws IOException {
        Board board = new Board("Arrastado para dentro");
        Card section = frame("f", "Tema", 500, 0);
        Card card = new Card("c", 50, 120); // começa fora da seção: ligar é permitido
        card.resize(100, 60);
        board.addCard(card);
        board.addCard(section);
        Connection arrow = board.connect(card, section, ConnectionStyle.DOUBLE).orElseThrow();
        arrow.setLabel("parte de");
        card.setX(650); // depois de ligado, o card é arrastado para dentro da seção
        card.setY(120);
        assertTrue(board.connect(section, card).isEmpty(), "uma seta nova entre os dois continua recusada");
        Path folder = dir.resolve("seta-dentro");

        storage.save(board, folder);
        Board loaded = storage.load(folder).board();

        assertEquals(1, loaded.getConnections().size(), "a seta não some ao reabrir");
        Connection back = loaded.getConnections().get(0);
        assertEquals(arrow.getId(), back.getId());
        assertEquals("c", back.getSource().getId());
        assertEquals("f", back.getTarget().getId());
        assertEquals("parte de", back.getLabel());
        assertEquals(ConnectionStyle.DOUBLE, back.getStyle());
        assertEquals(650, back.getSource().getX());

        // E continua sendo gravada de novo, igual: abrir e salvar não perde nem muda a seta.
        Path again = dir.resolve("seta-dentro-2");
        storage.save(loaded, again);
        assertEquals(1, storage.load(again).board().getConnections().size());
    }
}
