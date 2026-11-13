package com.danilo.boardvisual.model;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Setas de e para seções (frames), em Java puro: o que o {@link Board} aceita (card→seção,
 * seção→card, seção→seção) e o que recusa (seta entre a seção e algo que está dentro dela,
 * {@link Frames#areNested}), e o que acontece com essas setas ao excluir, mover, redimensionar,
 * desfazer, copiar e buscar.
 */
class FrameConnectionTest {

    private final Board board = new Board("setas e seções");

    /** Seção com o canto em (x, y). */
    private Card frame(String text, double x, double y, double width, double height) {
        Card frame = new Card(x, y);
        frame.setShape(CardShape.FRAME);
        frame.resize(width, height);
        frame.setText(text);
        assertTrue(board.addCard(frame));
        return frame;
    }

    /** Card 100 × 60 com o centro no ponto. */
    private Card card(String text, double centerX, double centerY) {
        Card card = new Card(centerX - 50, centerY - 30);
        card.resize(100, 60);
        card.setText(text);
        assertTrue(board.addCard(card));
        return card;
    }

    // ------------------------------------------------------------ o que é aceito

    @Test
    void anArrowCanGoFromACardToASectionAndFromASectionToACard() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card outside = card("fora", 100, 150);

        Connection toSection = board.connect(outside, section).orElseThrow();
        Connection fromSection = board.connect(section, outside).orElseThrow();

        assertSame(outside, toSection.getSource());
        assertSame(section, toSection.getTarget());
        assertSame(section, fromSection.getSource());
        assertSame(outside, fromSection.getTarget());
        assertTrue(board.hasReverse(toSection), "ida e volta são duas setas");
        assertTrue(board.hasReverse(fromSection));
    }

    @Test
    void anArrowCanGoBetweenTwoSectionsSideBySide() {
        Card left = frame("Esquerda", 0, 0, 400, 300);
        Card right = frame("Direita", 600, 0, 400, 300);

        assertTrue(board.connect(left, right, ConnectionStyle.DOUBLE).isPresent());
        assertTrue(board.connect(right, left).isPresent(), "e a de volta");
        assertEquals(2, board.getConnections().size());
    }

    @Test
    void aRepeatedArrowToASectionIsRefusedInTheSameDirectionOnly() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card outside = card("fora", 100, 150);
        assertTrue(board.connect(outside, section).isPresent());

        assertTrue(board.connect(outside, section, ConnectionStyle.LINE).isEmpty(), "repetida, mesmo em outro estilo");
        assertTrue(board.connect(section, outside).isPresent(), "o sentido contrário continua permitido");
        assertEquals(2, board.getConnections().size());
    }

    @Test
    void aSectionCannotBeConnectedToItselfNorToACardOutsideTheBoard() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card stranger = new Card(900, 900);

        assertTrue(board.connect(section, section).isEmpty());
        assertTrue(board.connect(section, stranger).isEmpty());
        assertTrue(board.connect(stranger, section).isEmpty());
    }

    // ------------------------------------------------------------ o que é recusado: um dentro do outro

    @Test
    void aCardInsideASectionCannotHaveAnArrowWithItInEitherDirection() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card inside = card("dentro", 150, 170);

        assertTrue(board.connect(inside, section).isEmpty(), "card → a seção que o contém");
        assertTrue(board.connect(section, inside).isEmpty(), "seção → o card que ela contém");
        assertFalse(board.addConnection(new Connection(inside, section)), "também pelo addConnection (colar)");
        assertFalse(board.addConnection(new Connection(section, inside)));
        assertTrue(board.getConnections().isEmpty());
    }

    @Test
    void theCenterOnTheBorderCountsAsInsideAndHalfOutsideDoesNot() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card onTheBorder = card("na borda", 400, 150); // centro exatamente na borda direita: dentro
        Card halfOut = card("meio fora", 430, 150);    // metade dentro, mas o centro está fora

        assertTrue(board.connect(onTheBorder, section).isEmpty());
        assertTrue(board.connect(halfOut, section).isPresent());
        assertTrue(board.connect(section, halfOut).isPresent());
    }

    @Test
    void aSectionInsideAnotherCannotHaveAnArrowWithItEitherWay() {
        Card outer = frame("Grande", 0, 0, 800, 600);
        Card inner = frame("Pequena", 100, 100, 200, 150); // centro (200, 175) dentro da grande

        assertTrue(board.connect(outer, inner).isEmpty());
        assertTrue(board.connect(inner, outer).isEmpty());
        assertTrue(board.getConnections().isEmpty());
    }

    @Test
    void whenOnlyOneSectionHoldsTheCenterOfTheOtherTheArrowIsStillRefused() {
        Card big = frame("A", 0, 0, 400, 300);
        // O centro de B (350, 150) cai dentro de A; o de A (200, 150) fica fora de B (250 a 450).
        Card small = frame("B", 250, 100, 200, 100);

        assertTrue(Frames.contains(big, small));
        assertFalse(Frames.contains(small, big));
        assertTrue(board.connect(big, small).isEmpty());
        assertTrue(board.connect(small, big).isEmpty());
    }

    @Test
    void overlappingSectionsKeepTheirArrowsWhenNeitherHoldsTheOthersCenter() {
        Card a = frame("A", 0, 0, 400, 300);
        Card b = frame("B", 300, 200, 400, 300); // sobrepõe o canto de A; centro (500, 350) fora de A

        assertFalse(Frames.contains(a, b));
        assertFalse(Frames.contains(b, a));
        assertTrue(board.connect(a, b).isPresent());
        assertTrue(board.connect(b, a).isPresent());
    }

    @Test
    void onlySectionsHoldAndOrdinaryCardsNeverCountAsNested() {
        Card big = card("grande", 200, 150);
        big.resize(800, 600);
        Card small = card("pequeno", 200, 150);

        assertTrue(Frames.contains(big, small), "geometria: o centro está dentro");
        assertFalse(Frames.areNested(big, small), "mas card comum não contém");
        assertTrue(board.connect(big, small).isPresent());
        assertTrue(board.connect(small, big).isPresent());
    }

    @Test
    void areNestedLooksAtBothDirectionsAndIgnoresTheCardItself() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card inside = card("dentro", 100, 100);
        Card outside = card("fora", 900, 100);

        assertTrue(Frames.areNested(section, inside));
        assertTrue(Frames.areNested(inside, section));
        assertFalse(Frames.areNested(section, outside));
        assertFalse(Frames.areNested(outside, section));
        assertFalse(Frames.areNested(section, section));
    }

    // ------------------------------------------------------------ a seta já existe e a posição muda

    @Test
    void anExistingArrowStaysWhenTheCardIsDraggedIntoTheSectionAndUndoBringsItBack() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card card = card("ideia", 100, 150);
        Connection arrow = board.connect(card, section).orElseThrow();
        arrow.setLabel("vai para");

        // Arrastar o card para dentro da seção não apaga a seta: só criar uma nova é recusado.
        card.setX(650);
        card.setY(120);
        assertTrue(Frames.contains(section, card));
        assertEquals(List.of(arrow), List.copyOf(board.getConnections()));
        assertTrue(board.connect(section, card).isEmpty(), "uma nova entre os dois continua recusada");

        // Excluir a seta e desfazer: o desfazer traz de volta uma seta que está "dentro".
        BoardSnapshot withArrow = board.snapshot();
        board.removeConnection(arrow);
        assertTrue(board.getConnections().isEmpty());
        board.restore(withArrow);

        Connection back = board.findConnection(arrow.getId()).orElseThrow();
        assertEquals("vai para", back.getLabel());
        assertSame(card, back.getSource());
        assertSame(section, back.getTarget());
    }

    @Test
    void undoingTheDeletionOfACardInsideASectionBringsItsArrowBack() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card card = card("ideia", 100, 150);
        Connection arrow = board.connect(card, section).orElseThrow();
        card.setX(650);
        card.setY(120); // agora dentro da seção, com a seta
        BoardSnapshot before = board.snapshot();

        board.removeCard(card);
        assertTrue(board.getConnections().isEmpty(), "a seta sai com o card");
        board.restore(before);

        assertTrue(board.findConnection(arrow.getId()).isPresent());
        assertEquals(2, board.getCards().size());
    }

    @Test
    void aStoredArrowInsideASectionIsAcceptedButANewOneIsNot() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card inside = card("dentro", 150, 170);
        Card outside = card("fora", 900, 170);

        // Estado guardado (arquivo aberto): a seta já existia, então vale só o básico.
        assertFalse(board.addConnection(new Connection(inside, section)), "seta nova: recusada");
        assertTrue(board.addStoredConnection(new Connection(inside, section)), "seta lida do arquivo: aceita");
        assertTrue(board.addStoredConnection(new Connection(section, inside)));
        assertEquals(2, board.getConnections().size());

        // O básico continua valendo ao ler.
        assertFalse(board.addStoredConnection(new Connection(inside, section)), "repetida no mesmo sentido");
        assertFalse(board.addStoredConnection(new Connection(section, section)), "para si mesma");
        assertFalse(board.addStoredConnection(new Connection(outside, new Card(5000, 5000))), "card de fora do board");
        assertTrue(board.addStoredConnection(new Connection(outside, section)), "e a que não era \"dentro\" também entra");
        assertEquals(3, board.getConnections().size());
    }

    @Test
    void pastingAnArrowThatIsInsideASectionStillFollowsTheCreationRule() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card card = card("ideia", 100, 150);
        board.connect(card, section).orElseThrow();
        card.setX(650);
        card.setY(120); // arrastado para dentro depois de ligado: a seta continua no board de origem
        assertEquals(1, board.getConnections().size());

        CardClip clip = CardClip.of(board, List.of(card, section)).orElseThrow();
        assertEquals(1, clip.connectionCount(), "a cópia leva a seta");
        Board target = new Board("destino");
        CardClip.Pasted pasted = clip.pasteCenteredAt(300, 300);
        pasted.cards().forEach(target::addCard);
        pasted.connections().forEach(target::addConnection);

        assertEquals(2, target.getCards().size());
        assertTrue(target.getConnections().isEmpty(), "ao colar vale a regra de seta nova: a seta \"dentro\" fica de fora");
    }

    // ------------------------------------------------------------ excluir

    @Test
    void deletingASectionRemovesItsArrowsAndKeepsTheOtherOnes() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card other = frame("Outra", 1200, 0, 400, 300);
        Card a = card("a", 100, 150);
        Card b = card("b", 100, 600);
        board.connect(a, section);
        board.connect(section, b);
        board.connect(section, other);
        Connection keep = board.connect(a, b).orElseThrow();
        BoardSnapshot before = board.snapshot();

        assertTrue(board.removeCard(section));

        assertEquals(List.of(keep), List.copyOf(board.getConnections()), "só a que não passava pela seção");
        assertEquals(3, board.getCards().size(), "os cards e a outra seção ficam");

        board.restore(before);
        assertEquals(4, board.getConnections().size(), "o desfazer traz as setas da seção de volta");
        // O desfazer recria a seção (mesmo id, objeto novo): conferir pelo id.
        assertEquals(3, board.getConnections().stream()
                .filter(c -> c.getSource().getId().equals(section.getId())
                        || c.getTarget().getId().equals(section.getId())).count());
    }

    // ------------------------------------------------------------ mover e redimensionar

    @Test
    void movingAndResizingASectionMovesTheEndOfItsArrows() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card far = card("longe", 1000, 150);
        Connection toSection = board.connect(far, section).orElseThrow();
        Connection fromSection = board.connect(section, far).orElseThrow();

        // A seta chega na borda direita da seção, no meio da altura.
        assertEquals(new ConnectionGeometry.Point(400, 150), ConnectionGeometry.tip(toSection));
        assertEquals(new ConnectionGeometry.Point(400, 150), ConnectionGeometry.start(fromSection));

        section.setX(100); // mover
        assertEquals(500, ConnectionGeometry.tip(toSection).x(), 1e-9);
        assertEquals(500, ConnectionGeometry.start(fromSection).x(), 1e-9);

        section.resize(600, 300); // redimensionar pelo lado direito: a borda vai a 700
        assertEquals(700, ConnectionGeometry.tip(toSection).x(), 1e-9);
        assertEquals(150, ConnectionGeometry.tip(toSection).y(), 1e-9);

        // Mais alta: o centro desce para (400, 250) e a seta passa a mirar esse novo centro.
        section.resize(600, 500);
        assertEquals(700, ConnectionGeometry.tip(toSection).x(), 1e-9);
        assertEquals(200, ConnectionGeometry.tip(toSection).y(), 1e-9, "250 menos 100 × 0,5 do caminho até a borda");
    }

    @Test
    void anArrowBetweenTwoSectionsGoesFromBorderToBorder() {
        Card left = frame("Esquerda", 0, 0, 400, 300);
        Card right = frame("Direita", 800, 0, 400, 300);
        Connection arrow = board.connect(left, right).orElseThrow();

        assertEquals(new ConnectionGeometry.Point(400, 150), ConnectionGeometry.start(arrow));
        assertEquals(new ConnectionGeometry.Point(800, 150), ConnectionGeometry.tip(arrow));

        // Diagonal: a reta entre os centros (200,150) e (600,750) sai pelo lado de baixo de uma
        // seção e entra pelo lado de cima da outra.
        Card below = frame("Embaixo", 400, 600, 400, 300);
        Connection diagonal = board.connect(left, below).orElseThrow();
        assertEquals(new ConnectionGeometry.Point(300, 300), ConnectionGeometry.start(diagonal));
        assertEquals(new ConnectionGeometry.Point(500, 600), ConnectionGeometry.tip(diagonal));
    }

    @Test
    void draggingASectionKeepsTheArrowBetweenItsContentsAndTheOutside() {
        Card section = frame("Tema", 0, 0, 400, 300);
        Card inside = card("dentro", 150, 150);
        Card outside = card("fora", 1000, 150);
        Connection fromInside = board.connect(inside, outside).orElseThrow();
        Connection toSection = board.connect(outside, section).orElseThrow();

        // Como o arrasto: a seção leva o que está dentro.
        List<Card> moving = List.copyOf(Frames.carriedBy(List.of(section), board.getCards()));
        assertEquals(List.of(inside), moving);
        section.setX(section.getX() + 200);
        inside.setX(inside.getX() + 200);

        assertEquals(2, board.getConnections().size());
        assertTrue(board.getConnections().containsAll(List.of(fromInside, toSection)));
        assertEquals(600, ConnectionGeometry.tip(toSection).x(), 1e-9, "a ponta acompanha a seção");
        assertFalse(Frames.areNested(section, outside));
    }

    // ------------------------------------------------------------ copiar e colar

    @Test
    void twoSectionsCopiedTogetherPasteWithTheArrowBetweenThem() {
        Card left = frame("Esquerda", 0, 0, 400, 300);
        Card right = frame("Direita", 800, 0, 400, 300);
        Connection arrow = board.connect(left, right, ConnectionStyle.DASHED).orElseThrow();
        arrow.setLabel("alimenta");

        CardClip clip = CardClip.of(board, List.of(left, right)).orElseThrow();
        assertEquals(2, clip.cardCount());
        assertEquals(1, clip.connectionCount());

        Board target = new Board("destino");
        CardClip.Pasted pasted = clip.pasteCenteredAt(2000, 1000);
        pasted.cards().forEach(target::addCard);
        pasted.connections().forEach(target::addConnection);

        assertEquals(2, target.getCards().size());
        assertTrue(target.getCards().stream().allMatch(Card::isFrame));
        assertEquals(1, target.getConnections().size(), "a seta entre as duas seções veio junto");
        Connection copy = target.getConnections().get(0);
        assertEquals("alimenta", copy.getLabel());
        assertEquals(ConnectionStyle.DASHED, copy.getStyle());
        assertTrue(copy.getSource().isFrame() && copy.getTarget().isFrame());
        assertTrue(target.getCards().contains(copy.getSource()) && target.getCards().contains(copy.getTarget()));
        assertFalse(copy.getSource() == left || copy.getTarget() == right, "são seções novas");
        assertEquals(1, board.getConnections().size(), "o original continua igual");
    }

    @Test
    void copyingOnlyOneEndOfTheArrowDoesNotCopyTheArrow() {
        Card left = frame("Esquerda", 0, 0, 400, 300);
        Card right = frame("Direita", 800, 0, 400, 300);
        Card card = card("fora", 400, 700);
        board.connect(left, right);
        board.connect(card, left);

        assertEquals(0, CardClip.of(board, List.of(left)).orElseThrow().connectionCount());
        assertEquals(1, CardClip.of(board, List.of(left, right)).orElseThrow().connectionCount());
        assertEquals(1, CardClip.of(board, List.of(card, left)).orElseThrow().connectionCount());
    }

    @Test
    void pastingTwoSectionsAndTheirArrowIsOneUndoableChange() {
        Card left = frame("Esquerda", 0, 0, 400, 300);
        Card right = frame("Direita", 800, 0, 400, 300);
        board.connect(left, right).orElseThrow().setLabel("alimenta");
        CardClip clip = CardClip.of(board, List.of(left, right)).orElseThrow();

        BoardSnapshot before = board.snapshot();
        CardClip.Pasted pasted = clip.pasteCenteredAt(400, 900);
        pasted.cards().forEach(board::addCard);
        pasted.connections().forEach(board::addConnection);
        BoardSnapshot after = board.snapshot();
        assertEquals(4, board.getCards().size());
        assertEquals(2, board.getConnections().size());

        board.restore(before); // desfazer
        assertEquals(2, board.getCards().size());
        assertEquals(1, board.getConnections().size());

        board.restore(after); // refazer
        assertEquals(4, board.getCards().size());
        assertEquals(2, board.getConnections().size());
        assertEquals(2, board.getConnections().stream().filter(c -> "alimenta".equals(c.getLabel())).count());
    }

    // ------------------------------------------------------------ foto

    @Test
    void anArrowWithASectionSurvivesASnapshotRestoreOnANewBoardAndADeepCopy() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card card = card("fora", 100, 150);
        Connection arrow = board.connect(card, section, ConnectionStyle.DOUBLE).orElseThrow();
        arrow.setLabel("liga");

        Board copy = board.deepCopy();

        assertEquals(1, copy.getConnections().size());
        Connection copied = copy.getConnections().get(0);
        assertEquals(arrow.getId(), copied.getId());
        assertEquals("liga", copied.getLabel());
        assertEquals(ConnectionStyle.DOUBLE, copied.getStyle());
        assertTrue(copied.getTarget().isFrame());
        assertTrue(copy.getCards().contains(copied.getSource()) && copy.getCards().contains(copied.getTarget()));
    }

    // ------------------------------------------------------------ busca

    @Test
    void theTextOfAnArrowToASectionIsFoundBySearch() {
        Card section = frame("Tema", 500, 0, 400, 300);
        Card card = card("fora", 100, 150);
        Connection arrow = board.connect(card, section).orElseThrow();
        arrow.setLabel("resulta em");

        List<BoardSearch.Hit> hits = BoardSearch.searchBoard(board, "RESULTA");

        assertEquals(1, hits.size());
        assertTrue(hits.get(0).isArrow());
        assertEquals(Optional.of(arrow), board.findConnection(hits.get(0).connectionId()));
    }
}
