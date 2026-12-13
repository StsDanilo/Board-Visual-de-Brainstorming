package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.Card;
import com.danilo.boardvisual.persistence.BoardStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A pilha de navegação quando o board principal é trocado por outra versão dele ("Recarregar do disco"). A versão
 * "nova" é feita como na vida real: salvar, abrir (objetos novos, mesmos ids) e mudar.
 *
 * <pre>
 * Principal
 *   Projeto A
 *     Orçamento
 *   Projeto B
 *     Custos
 * </pre>
 */
class NavigationPathReplaceRootTest {

    private final Board root = new Board("Principal");
    private final Card projectA = cardBoard(root, "Projeto A");
    private final Card budget = cardBoard(projectA.getChildBoard(), "Orçamento");
    private final Card projectB = cardBoard(root, "Projeto B");
    private final Card costs = cardBoard(projectB.getChildBoard(), "Custos");

    private final NavigationPath<String> path = new NavigationPath<>("padrão");

    @TempDir
    Path dir;

    @BeforeEach
    void open() {
        path.openRoot(root);
    }

    private static Card cardBoard(Board parent, String text) {
        Card card = new Card(parent.getCards().size() * 300, 0);
        card.setText(text);
        card.setChildBoard(new Board(""));
        parent.addCard(card);
        return card;
    }

    private Board newVersion(Consumer<Board> change) throws IOException {
        BoardStorage storage = new BoardStorage();
        storage.save(root, dir.resolve("Mapa"));
        Board loaded = storage.load(dir.resolve("Mapa")).board();
        change.accept(loaded);
        return loaded;
    }

    private static Card find(Board board, Card original) {
        return board.findCard(original.getId()).orElseThrow();
    }

    private List<Board> boards() {
        return path.levels().stream().map(NavigationPath.Level::board).toList();
    }

    private List<String> views() {
        return path.levels().stream().map(NavigationPath.Level::viewState).toList();
    }

    private void enterWithViews(Card... cards) {
        path.current().setViewState("visão 0");
        int depth = 1;
        for (Card card : cards) {
            path.enter(card);
            path.current().setViewState("visão " + depth++);
        }
    }

    @Test
    void staysOnTheSameBoardWithTheViewOfEveryLevel() throws IOException {
        enterWithViews(projectA, budget);
        Board fresh = newVersion(board -> { });

        path.replaceRoot(fresh);

        Card freshA = find(fresh, projectA);
        Card freshBudget = find(freshA.getChildBoard(), budget);
        assertEquals(List.of(fresh, freshA.getChildBoard(), freshBudget.getChildBoard()), boards(),
                "os três níveis, com os objetos da versão nova");
        assertEquals(List.of("visão 0", "visão 1", "visão 2"), views());
        assertNotSame(root, path.root());
        assertSame(freshBudget, path.current().card(), "o card do nível é o da versão nova (o nome vem dele)");
        assertTrue(path.back());
        assertEquals(freshA.getChildBoard(), path.current().board());
    }

    @Test
    void goesToTheNearestAncestorWhenTheBoardOnScreenIsGone() throws IOException {
        enterWithViews(projectA, budget);
        Board fresh = newVersion(board -> {
            Board insideA = find(board, projectA).getChildBoard();
            insideA.removeCard(find(insideA, budget));
        });

        path.replaceRoot(fresh);

        assertEquals(List.of(fresh, find(fresh, projectA).getChildBoard()), boards());
        assertEquals(List.of("visão 0", "visão 1"), views());
    }

    @Test
    void goesToTheRootWhenTheWholeBranchIsGone() throws IOException {
        enterWithViews(projectA, budget);
        Board fresh = newVersion(board -> board.removeCard(find(board, projectA)));

        path.replaceRoot(fresh);

        assertEquals(List.of(fresh), boards());
        assertEquals(List.of("visão 0"), views());
        assertFalse(path.canGoBack());
    }

    @Test
    void followsABoardThatWasMovedToAnotherCard() throws IOException {
        enterWithViews(projectA, budget);
        Board fresh = newVersion(board -> {
            Board insideA = find(board, projectA).getChildBoard();
            Card moved = find(insideA, budget);
            insideA.removeCard(moved);
            find(board, projectB).getChildBoard().addCard(moved);
        });

        path.replaceRoot(fresh);

        Board insideB = find(fresh, projectB).getChildBoard();
        assertEquals(List.of(fresh, insideB, find(insideB, budget).getChildBoard()), boards());
        assertEquals(List.of("visão 0", "padrão", "visão 2"), views(), "o nível novo no caminho começa na visão padrão");
    }

    @Test
    void theWayBackFromALinkStillLeadsToTheOrigin() throws IOException {
        enterWithViews(projectB, costs);
        path.jumpTo(budget.getChildBoard().getId());
        Board fresh = newVersion(board -> { });

        path.replaceRoot(fresh);

        assertTrue(path.backReturnsToJumpOrigin());
        Board insideB = find(fresh, projectB).getChildBoard();
        List<NavigationPath.Level<String>> origin = path.current().returnPath();
        assertSame(find(insideB, costs), origin.get(origin.size() - 1).card(),
                "a origem já é a da versão nova: a dica do voltar mostra o nome de agora");
        assertTrue(path.back());
        assertEquals(List.of(fresh, insideB, find(insideB, costs).getChildBoard()), boards());
        assertEquals(List.of("visão 0", "visão 1", "visão 2"), views());
    }

    @Test
    void theWayBackIsForgottenWhenTheOriginNoLongerExists() throws IOException {
        enterWithViews(projectB, costs);
        path.jumpTo(budget.getChildBoard().getId());
        Board fresh = newVersion(board -> {
            Board insideB = find(board, projectB).getChildBoard();
            insideB.removeCard(find(insideB, costs));
        });

        path.replaceRoot(fresh);

        assertEquals(find(find(fresh, projectA).getChildBoard(), budget).getChildBoard(), path.current().board());
        assertFalse(path.backReturnsToJumpOrigin(), "voltar passa a ser ir ao pai");
        assertTrue(path.back());
        assertEquals(find(fresh, projectA).getChildBoard(), path.current().board());
    }

    @Test
    void theWayBackFromALinkThatLandedOnTheRootStillWorks() throws IOException {
        enterWithViews(projectA);
        path.jumpTo(root.getId());
        Board fresh = newVersion(board -> { });

        path.replaceRoot(fresh);

        assertEquals(List.of(fresh), boards());
        assertTrue(path.backReturnsToJumpOrigin());
        assertTrue(path.back());
        assertEquals(find(fresh, projectA).getChildBoard(), path.current().board());
    }

    @Test
    void theRootKeepsItsViewEvenWhenTheNewFileHasAnotherRootId() {
        enterWithViews(projectA);
        Board other = new Board("Outro");

        path.replaceRoot(other);

        assertEquals(List.of(other), boards());
        assertEquals(List.of("visão 0"), views());
    }

    @Test
    void withNothingOpenItIsTheSameAsOpening() {
        NavigationPath<String> empty = new NavigationPath<>("padrão");

        empty.replaceRoot(root);

        assertSame(root, empty.root());
        assertEquals("padrão", empty.current().viewState());
    }
}
