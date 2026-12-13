package com.danilo.boardvisual.view;

import com.danilo.boardvisual.model.AppVersion;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

import java.util.List;

/** O corpo da janela "Sobre": o que cada versão trouxe, da mais nova para a mais antiga; rola se não couber. */
public class AboutContent extends ScrollPane {

    public AboutContent(List<AppVersion.Release> history) {
        getStyleClass().add("about-content");
        VBox list = new VBox();
        list.getStyleClass().add("about-list");
        for (AppVersion.Release release : history) {
            Label title = new Label("Versão " + release.number() + "  ·  " + release.date());
            title.getStyleClass().add("about-version");
            list.getChildren().add(title);
            for (String change : release.changes()) {
                Label line = new Label("•  " + change);
                line.setWrapText(true);
                line.getStyleClass().add("about-change");
                list.getChildren().add(line);
            }
        }
        setContent(list);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setPrefViewportWidth(460);
        setPrefViewportHeight(300);
    }
}
