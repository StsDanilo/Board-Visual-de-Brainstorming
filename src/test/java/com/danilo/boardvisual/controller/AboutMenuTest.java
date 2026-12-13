package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.model.AppVersion;
import com.danilo.boardvisual.view.AboutContent;
import com.danilo.boardvisual.view.MainWindow;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** O menu "Sobre" e o que a janela dele mostra (a janela em si é trocada: travaria o teste). */
class AboutMenuTest {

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

    @Test
    void theAboutMenuIsInTheTopBarAndOpensTheWindow() {
        onFx(() -> {
            Stage stage = new Stage();
            MainWindow window = new MainWindow();
            MainController main = new MainController(stage, window, url -> { });
            stage.setScene(new Scene(window, 1200, 800));
            int[] opened = {0};
            main.setAboutDialog(() -> opened[0]++);

            List<Menu> menus = window.getMenuBar().getMenus();
            Menu about = menus.get(menus.size() - 1);
            assertEquals("Sobre", about.getText());
            assertSame(window.getAboutItem(), about.getItems().get(0));

            window.getAboutItem().fire();
            assertEquals(1, opened[0]);

            main.getPresentation().start();
            window.getAboutItem().fire();
            assertEquals(1, opened[0], "na apresentação nada abre por cima da tela cheia");
            main.getPresentation().stop();
            return null;
        });
    }

    @Test
    void theWindowListsEveryVersionWithItsDateAndChanges() {
        onFx(() -> {
            AboutContent content = new AboutContent(AppVersion.HISTORY);

            List<String> shown = new ArrayList<>();
            ((Parent) content.getContent()).getChildrenUnmodifiable()
                    .forEach(node -> shown.add(((Label) node).getText()));

            List<String> expected = new ArrayList<>();
            for (AppVersion.Release release : AppVersion.HISTORY) {
                expected.add("Versão " + release.number() + "  ·  " + release.date());
                release.changes().forEach(change -> expected.add("•  " + change));
            }
            assertEquals(expected, shown);
            assertEquals(VBox.class, content.getContent().getClass());
            return null;
        });
    }
}
