package com.danilo.boardvisual.view;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * A faixa "O arquivo mudou no disco", sobre o canvas, com <b>Recarregar</b> e <b>Ignorar</b>. Aparece ao voltar
 * para a janela quando o arquivo aberto foi mudado por fora; quem decide quando é o {@code MainController}.
 * Os botões não pegam o foco: a faixa não interrompe quem está digitando.
 */
public class DiskChangeBanner extends HBox {

    private final Button reloadButton = new Button("Recarregar");
    private final Button ignoreButton = new Button("Ignorar");

    public DiskChangeBanner() {
        getStyleClass().add("disk-banner");
        Label text = new Label("O arquivo mudou no disco.");
        reloadButton.getStyleClass().add("disk-banner-reload");
        reloadButton.setFocusTraversable(false);
        ignoreButton.setFocusTraversable(false);
        getChildren().addAll(text, reloadButton, ignoreButton);
        setAlignment(Pos.CENTER);
        // Numa StackPane, só o tamanho do conteúdo (senão a faixa cobriria o canvas e pegaria os cliques).
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    public Button getReloadButton() {
        return reloadButton;
    }

    public Button getIgnoreButton() {
        return ignoreButton;
    }
}
