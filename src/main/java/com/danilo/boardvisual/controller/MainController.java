package com.danilo.boardvisual.controller;

import com.danilo.boardvisual.export.PdfExporter;
import com.danilo.boardvisual.export.PngExporter;
import com.danilo.boardvisual.export.SvgExporter;
import com.danilo.boardvisual.model.AppVersion;
import com.danilo.boardvisual.model.Board;
import com.danilo.boardvisual.model.BoardTree;
import com.danilo.boardvisual.persistence.BoardImages;
import com.danilo.boardvisual.persistence.BoardStorage;
import com.danilo.boardvisual.persistence.FileStamp;
import com.danilo.boardvisual.view.AboutContent;
import com.danilo.boardvisual.view.BoardRenderer;
import com.danilo.boardvisual.view.BoardView;
import com.danilo.boardvisual.view.DiskChangeBanner;
import com.danilo.boardvisual.view.MainWindow;
import com.danilo.boardvisual.view.ScreenTextMetrics;
import com.danilo.boardvisual.view.Tool;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * Liga a janela aos controllers de interação e cuida das ações de arquivo
 * (novo, abrir, recarregar, salvar).
 */
public class MainController {

    private static final String APP_NAME = "BoardVisual";
    private static final String DEFAULT_BOARD_NAME = "Sem título";
    /** Aviso do {@code Ctrl+S} quando não há o que gravar. */
    static final String NOTHING_TO_SAVE = "Sem alterações para salvar.";
    /** Aviso do "Recarregar do disco" que deu certo. */
    static final String RELOADED = "Board recarregado do disco.";

    private final Stage stage;
    private final MainWindow window;
    private final BoardView boardView;
    private final ObjectProperty<Tool> activeTool;
    private final BoardStorage storage = new BoardStorage();

    private final CanvasController canvasController;
    private final SelectionActionsController selectionActionsController;
    private final KeyboardController keyboardController;
    private final EditHistory history;
    private final NavigationController navigation;
    private final ImageController images;
    private final CardContextMenuController contextMenu;
    private final LinkController links;
    private final BoardLinkController boardLinks;
    private final StackOrderController stackOrder;
    private final LockController locks;
    private final ConnectionEditController connectionEdits;
    private final ClipboardController clipboard;
    private final ViewFitController viewFit;
    private final SearchController search;
    private final PresentationController presentation;

    /** Pasta do save atual; nula se o board nunca foi salvo ou veio de um .json antigo. */
    private Path currentFolder;
    /** .json antigo aberto e ainda não salvo no formato novo (pasta); nulo nos demais casos. */
    private Path legacyFile;
    /**
     * A linha de base do "Salvar": o JSON do board principal (a árvore inteira) logo depois de abrir e logo depois
     * de cada salvamento bem-sucedido. O {@code Ctrl+S} só grava se o JSON de agora for diferente deste; o texto
     * vem do próprio {@link BoardStorage#serialize}, o mesmo que seria gravado, então comparar é comparar conteúdo
     * (não os bytes do arquivo, nem o que a ferramenta que o gerou escapou ou não).
     */
    private String savedJson;
    /** Se, logo antes de o último board ser mostrado, o JSON ainda era igual à linha de base ({@link #rememberIfUnchanged}). */
    private boolean unchangedBeforeShow;
    /** Diálogo de salvar das exportações PNG e SVG (o nativo; os roteiros de teste trocam). */
    private ExportDialog exportDialog;
    /** Diálogo do "Salvar como" (o nativo; os roteiros de teste trocam). */
    private ExportDialog saveAsDialog;
    /** Pergunta do "Recarregar" com alterações não salvas: descartar? (o diálogo; os roteiros de teste trocam). */
    private BooleanSupplier discardDialog = this::askToDiscard;
    /** Quem mostra os erros de arquivo (o diálogo; os roteiros de teste trocam, para não travar). */
    private BiConsumer<String, Exception> errorReporter =
            (header, e) -> showMessage(Alert.AlertType.ERROR, header, e.getMessage());
    /** Há um arquivo aberto (pasta ou .json antigo) para recarregar? */
    private final BooleanProperty hasSourceFile = new SimpleBooleanProperty(this, "hasSourceFile", false);
    /** A impressão ({@link FileStamp}) do arquivo aberto como o app o leu ou gravou; nula se não há arquivo. */
    private String diskStamp;
    /** A impressão que o usuário mandou ignorar na faixa: a mesma mudança não aparece de novo. */
    private String ignoredStamp;
    /** Pergunta do "Salvar" quando o arquivo mudou por fora (o diálogo; os roteiros de teste trocam). */
    private ConflictDialog conflictDialog = this::askAboutConflict;
    /** A janela "Sobre" (os roteiros de teste trocam). */
    private Runnable aboutDialog = this::showAbout;

    /**
     * @param linkOpener abre os links dos cards no navegador (na aplicação,
     *                   {@code HostServices::showDocument}; nos roteiros de teste, um interceptador)
     */
    public MainController(Stage stage, MainWindow window, LinkController.Opener linkOpener) {
        this.stage = stage;
        this.window = window;
        this.boardView = window.getBoardView();
        this.activeTool = window.getToolBar().activeToolProperty();
        this.exportDialog = chooser -> chooser.showSaveDialog(stage);
        this.saveAsDialog = chooser -> chooser.showSaveDialog(stage);

        boardView.setActiveTool(activeTool.get());
        activeTool.addListener((obs, old, tool) -> boardView.setActiveTool(tool));

        history = new EditHistory(boardView::getBoard);
        canvasController = new CanvasController(
                boardView, activeTool, window.getToolBar().currentColorProperty(), history);
        CardDragController cardDragController = new CardDragController(boardView, activeTool, history);
        new CardResizeController(boardView, activeTool, history);
        ConnectionController connectionController = new ConnectionController(
                boardView, activeTool, window.getToolBar().connectionStyleProperty(), history);
        TextEditController textEditController = new TextEditController(history);
        selectionActionsController = new SelectionActionsController(
                boardView, window.getToolBar(), window.getSelectionToolbar(), history);
        PanelController panelController = new PanelController(
                boardView, window.getSelectionToolbar(), history, textEditController);
        navigation = new NavigationController(boardView, window.getBreadcrumb(), history);
        // O que o app muda sozinho ao mostrar um board aninhado (ver absorbAutomaticChanges) não é edição.
        navigation.addBeforeBoardShown(this::rememberIfUnchanged);
        navigation.addOnBoardShown(this::absorbAutomaticChanges);
        images = new ImageController(stage, boardView, activeTool, history);
        contextMenu = new CardContextMenuController(boardView);
        // Antes dos outros: Copiar / Recortar / Colar abrem o menu do card, como nos editores.
        clipboard = new ClipboardController(boardView, history, selectionActionsController, images,
                ClipboardController.systemOf(images), contextMenu);
        links = new LinkController(boardView, window.getSelectionToolbar(), history, linkOpener, contextMenu);
        boardLinks = new BoardLinkController(boardView, window.getSelectionToolbar(), history, navigation, contextMenu);
        stackOrder = new StackOrderController(boardView, window.getSelectionToolbar(), history, contextMenu);
        locks = new LockController(boardView, window.getSelectionToolbar(), history, contextMenu);
        selectionActionsController.setNotifier(window::showStatusMessage);
        clipboard.setNotifier(window::showStatusMessage);
        viewFit = new ViewFitController(boardView);
        viewFit.setNotifier(window::showStatusMessage);
        search = new SearchController(boardView, window.getSearchBar(), navigation);
        search.setNotifier(window::showStatusMessage);
        search.installOn(stage);
        // Apresentação (F5): filtro de eventos na janela, histórico congelado, avisos sem diálogo (3.27).
        presentation = new PresentationController(stage, window, navigation, panelController, history,
                activeTool, search, contextMenu, canvasController);
        panelController.setPresenting(presentation::isPresenting);
        links.setPresentation(presentation::isPresenting, window::showPresentationNotice);
        boardLinks.setPresentation(presentation::isPresenting, window::showPresentationNotice);
        connectionEdits = new ConnectionEditController(boardView, history);
        keyboardController = new KeyboardController(stage, boardView, activeTool, selectionActionsController,
                canvasController, panelController, navigation, stackOrder, locks, connectionEdits, search, this);
        CardTextFitController textFitController = new CardTextFitController();
        boardView.setCardViewInitializer(cardView -> {
            textFitController.attach(cardView);
            cardDragController.attach(cardView);
            connectionController.attach(cardView);
            textEditController.attach(cardView);
            panelController.attach(cardView);
            navigation.attach(cardView);
            links.attach(cardView);
            boardLinks.attach(cardView);
        });
        boardView.setConnectionViewInitializer(connectionEdits::attach);
        // Seta selecionada: os botões de estilo da barra mudam a seta.
        window.getToolBar().connectionSelectedProperty().bind(boardView.selectedConnectionProperty().isNotNull());
        window.getToolBar().setOnConnectionStylePicked(connectionEdits::applyStyleToSelected);

        wireMenu();
        DiskChangeBanner banner = window.getDiskBanner();
        banner.getReloadButton().setOnAction(e -> unlessPresenting(this::reload));
        banner.getIgnoreButton().setOnAction(e -> ignoreDiskChange());
        watchWindowFocus(stage.focusedProperty());
        newBoard();
    }

    /** Ao voltar para a janela, confere se o arquivo aberto mudou por fora ({@link #checkDiskChange}). */
    void watchWindowFocus(ObservableValue<Boolean> focused) {
        focused.addListener((obs, was, now) -> {
            if (now) {
                checkDiskChange();
            }
        });
    }

    /**
     * Mostra a faixa "o arquivo mudou no disco" se o conteúdo do arquivo aberto não é mais o que o app leu ou
     * gravou, e a tira se voltou a ser (ou se o arquivo sumiu: o {@code Ctrl+S} o recria). Uma mudança que o
     * usuário mandou ignorar não reaparece; a seguinte, sim. Na apresentação não faz nada.
     */
    void checkDiskChange() {
        if (presentation.isPresenting()) {
            return;
        }
        String now = stampOf(sourceFile());
        boolean changed = now != null && !now.equals(diskStamp);
        window.getDiskBanner().setVisible(changed && !now.equals(ignoredStamp));
    }

    private void ignoreDiskChange() {
        ignoredStamp = stampOf(sourceFile());
        window.getDiskBanner().setVisible(false);
    }

    /** A impressão do arquivo, ou {@code null} se não há arquivo, se ele sumiu ou não pôde ser lido. */
    private static String stampOf(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            return FileStamp.of(file);
        } catch (IOException e) {
            return null;
        }
    }

    /** O conteúdo do arquivo aberto é outro que o app não leu nem gravou? */
    private boolean changedOnDisk() {
        String now = stampOf(sourceFile());
        return now != null && !now.equals(diskStamp);
    }

    private void wireMenu() {
        // Na apresentação nada disso age (o menu está escondido e desabilitado; isto é a última barreira,
        // para quem dispara um item por código): sem editar, sem abrir arquivo, sem diálogos por cima da tela cheia.
        window.getNewItem().setOnAction(e -> unlessPresenting(this::newBoard));
        window.getOpenItem().setOnAction(e -> unlessPresenting(this::open));
        window.getReloadItem().setOnAction(e -> unlessPresenting(this::reload));
        window.getSaveItem().setOnAction(e -> unlessPresenting(this::save));
        window.getSaveAsItem().setOnAction(e -> unlessPresenting(this::saveAs));
        window.getExportPdfItem().setOnAction(e -> unlessPresenting(this::exportPdf));
        window.getExportPngItem().setOnAction(e -> unlessPresenting(() -> exportPng(PngExporter.Background.WHITE)));
        window.getExportTransparentPngItem().setOnAction(
                e -> unlessPresenting(() -> exportPng(PngExporter.Background.TRANSPARENT)));
        window.getExportSvgItem().setOnAction(e -> unlessPresenting(() -> exportSvg(PngExporter.Background.WHITE)));
        window.getExportTransparentSvgItem().setOnAction(
                e -> unlessPresenting(() -> exportSvg(PngExporter.Background.TRANSPARENT)));
        window.getExitItem().setOnAction(e -> Platform.exit());
        window.getResetViewItem().setOnAction(e -> boardView.resetView());
        window.getFitAllItem().setOnAction(e -> viewFit.fitAll());
        window.getFitSelectionItem().setOnAction(e -> viewFit.fitSelection());
        window.getUndoItem().setOnAction(e -> unlessPresenting(this::undo));
        window.getRedoItem().setOnAction(e -> unlessPresenting(this::redo));
        window.getSelectAllItem().setOnAction(e -> unlessPresenting(boardView::selectAll));
        window.getSearchItem().setOnAction(e -> unlessPresenting(search::open));
        window.getCutItem().setOnAction(e -> unlessPresenting(clipboard::menuCut));
        window.getCopyItem().setOnAction(e -> unlessPresenting(clipboard::menuCopy));
        window.getPasteItem().setOnAction(e -> unlessPresenting(clipboard::menuPaste));
        window.getPresentItem().setOnAction(e -> presentation.start());
        window.getAboutItem().setOnAction(e -> unlessPresenting(() -> aboutDialog.run()));
        // Na apresentação o menu está escondido e todos os itens ficam desabilitados (os atalhos também): só ver e navegar.
        var presenting = window.presentingProperty();
        window.getUndoItem().disableProperty().bind(history.canUndoProperty().not().or(presenting));
        window.getRedoItem().disableProperty().bind(history.canRedoProperty().not().or(presenting));
        window.getReloadItem().disableProperty().bind(hasSourceFile.not().or(presenting));
        for (Menu menu : window.getMenuBar().getMenus()) {
            for (MenuItem item : menu.getItems()) {
                if (item != window.getUndoItem() && item != window.getRedoItem() && item != window.getPresentItem()
                        && item != window.getReloadItem()) {
                    item.disableProperty().bind(presenting);
                }
            }
        }
    }

    /** Modo apresentação (usado pelos roteiros de teste de interface). */
    public PresentationController getPresentation() {
        return presentation;
    }

    private void unlessPresenting(Runnable action) {
        if (!presentation.isPresenting()) {
            action.run();
        }
    }

    /** Menu de clique direito dos cards (as próximas funcionalidades acrescentam itens nele). */
    public CardContextMenuController getContextMenu() {
        return contextMenu;
    }

    /** Link externo dos cards (usado pelos roteiros de teste de interface). */
    public LinkController getLinks() {
        return links;
    }

    /** Link para outro board (usado pelos roteiros de teste de interface). */
    public BoardLinkController getBoardLinks() {
        return boardLinks;
    }

    /** Ordem de empilhamento (usado pelos roteiros de teste de interface). */
    public StackOrderController getStackOrder() {
        return stackOrder;
    }

    /** Travar/destravar cards (usado pelos roteiros de teste de interface). */
    public LockController getLocks() {
        return locks;
    }

    /** Seleção, exclusão e texto das setas (usado pelos roteiros de teste de interface). */
    public ConnectionEditController getConnectionEdits() {
        return connectionEdits;
    }

    /** Copiar, recortar e colar cards (usado pelos roteiros de teste de interface). */
    public ClipboardController getClipboard() {
        return clipboard;
    }

    /** Zoom para caber tudo / a seleção (usado pelos roteiros de teste de interface). */
    public ViewFitController getViewFit() {
        return viewFit;
    }

    /** Busca de texto (usado pelos roteiros de teste de interface). */
    public SearchController getSearch() {
        return search;
    }

    /** Navegação entre boards (usado pelos roteiros de teste de interface). */
    public NavigationController getNavigation() {
        return navigation;
    }

    /**
     * Desenha boards fora da tela (PDF e PNG) como a tela: mesmo CSS, mesmas
     * imagens e o mesmo marcador quebrado nos links para boards que não existem mais.
     */
    private BoardRenderer renderer() {
        return new BoardRenderer(stage.getScene().getStylesheets(), images.loader(),
                BoardTree.ids(navigation.getRoot())::contains);
    }

    public void undo() {
        boardView.requestFocus(); // conclui uma edição de texto em andamento antes de desfazer
        history.undo();
    }

    public void redo() {
        boardView.requestFocus();
        history.redo();
    }

    public void newBoard() {
        showBoard(new Board(DEFAULT_BOARD_NAME), null, null, null);
    }

    /**
     * Abre um save. O seletor mostra arquivos: o usuário escolhe o board.json
     * dentro da pasta do board, ou um .json antigo (decisão no DOCUMENTACAO.md, 3.9).
     */
    public void open() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Abrir board (escolha o board.json da pasta do board)");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Board (*.json)", "*.json"));
        startInCurrentLocation(chooser);
        File file = chooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        openFile(file.toPath());
    }

    /**
     * O que o "Abrir" faz depois de o usuário escolher o arquivo (separado do seletor, que é o nativo do
     * sistema, para os roteiros de teste abrirem um save sem diálogo).
     */
    void openFile(Path file) {
        // O Abrir também aceita a pasta: a impressão é sempre a do arquivo de dentro.
        String stamp = stampOf(Files.isDirectory(file) ? file.resolve(BoardStorage.BOARD_FILE) : file);
        try {
            BoardStorage.LoadedBoard loaded = storage.load(file);
            showBoard(loaded.board(), folderOf(loaded), loaded.isLegacy() ? file : null, stamp);
        } catch (IOException e) {
            showError("Não foi possível abrir o board.", e);
        }
    }

    /**
     * A pasta de um save recém-lido ({@code null} no .json antigo). O nome do board principal é o da pasta:
     * renomeá-la no Explorer vale ao reabrir.
     */
    private static Path folderOf(BoardStorage.LoadedBoard loaded) {
        if (loaded.folder() == null) {
            return null;
        }
        Path folder = loaded.folder().toAbsolutePath().normalize();
        loaded.board().setName(folderName(folder));
        return folder;
    }

    /**
     * "Recarregar do disco" (menu Arquivo e {@code Ctrl+R}): relê o arquivo aberto, para ver o que mudou por fora.
     * A tela fica no mesmo board (ou no ancestral mais próximo que ainda existe), com o zoom e a posição de cada
     * nível. Com alterações não salvas, pergunta antes de descartar. Se o arquivo não abre (sumiu, está pela
     * metade ou inválido), mostra o erro e o board da tela fica como está.
     */
    public void reload() {
        if (sourceFile() == null) {
            return; // board nunca salvo: não há o que reler
        }
        boardView.requestFocus(); // conclui uma edição de texto em andamento: ela conta como alteração
        if (hasUnsavedChanges() && !discardDialog.getAsBoolean()) {
            return;
        }
        reloadNow();
    }

    /** A releitura em si, sem perguntar (quem chama já tem a resposta do usuário). */
    private void reloadNow() {
        Path file = sourceFile();
        String stamp = stampOf(file); // antes de ler: mudando no meio, o pior caso é avisar à toa
        BoardStorage.LoadedBoard loaded;
        try {
            loaded = storage.load(file);
        } catch (IOException e) {
            errorReporter.accept("Não foi possível recarregar o board.", e);
            return;
        }
        Path folder = folderOf(loaded);
        contextMenu.getMenu().hide();
        history.clear(); // os passos de desfazer eram do board antigo
        images.reset(folder); // as imagens inseridas e não salvas são descartadas junto
        navigation.reloadRoot(loaded.board());
        fileShown(loaded.board(), folder, loaded.isLegacy() ? file : null, stamp);
        window.showStatusInfo(RELOADED);
    }

    /** O arquivo aberto: o board.json da pasta, o .json antigo, ou {@code null} num board nunca salvo. */
    private Path sourceFile() {
        return currentFolder != null ? currentFolder.resolve(BoardStorage.BOARD_FILE) : legacyFile;
    }

    /** Há o que perder ao trocar o board da tela pelo do disco? */
    private boolean hasUnsavedChanges() {
        return !unchangedSinceBaseline() || images.hasPendingImages();
    }

    public void save() {
        // Um board vindo de .json antigo também cai aqui: sem pasta, pede uma nova
        // e nunca sobrescreve o arquivo antigo.
        if (currentFolder == null) {
            saveAs();
        } else if (changedOnDisk()) {
            resolveConflict(); // antes do "nada a salvar": o que está na tela já não é o que está no disco
        } else if (nothingToSave()) {
            window.showStatusInfo(NOTHING_TO_SAVE);
        } else {
            saveTo(currentFolder);
        }
    }

    /**
     * "Salvar" com o arquivo mudado por fora: nada é gravado sem o usuário escolher entre recarregar (o que mudou
     * aqui se perde), sobrescrever (o que mudou por fora se perde) e salvar como cópia (os dois ficam).
     */
    private void resolveConflict() {
        boardView.requestFocus(); // conclui uma edição de texto em andamento
        switch (conflictDialog.ask(hasUnsavedChanges())) {
            case RELOAD -> reloadNow(); // a pergunta acabou de ser feita: não pergunta de novo
            case OVERWRITE -> saveTo(currentFolder);
            case SAVE_COPY -> saveAs();
            case CANCEL -> {
            }
        }
    }

    /**
     * Um save em pasta que já está no disco igual ao que o app gravaria agora: não há o que salvar, e o arquivo
     * (e a data dele) fica como está. Só vale quando todas estas coisas são verdade:
     * <ul>
     *   <li>o JSON de agora é igual à linha de base ({@link #savedJson}): comparar o conteúdo faz o desfazer que
     *       volta ao estado salvo também contar como "sem mudanças";</li>
     *   <li>não há imagem inserida esperando para ir a {@code imagens/}: ela só é copiada ao salvar, mesmo com o
     *       JSON igual (inserir e desfazer deixa o card fora do JSON, mas o arquivo da imagem continua pendente);</li>
     *   <li>o {@code board.json} ainda existe: apagado ou levado embora por fora, "sem alterações" enganaria, e
     *       o {@code Ctrl+S} tem de recriá-lo.</li>
     * </ul>
     * Board novo e {@code .json} antigo (sem pasta) nem chegam aqui: vão para o "Salvar como". E o "Salvar
     * como" não passa por esta checagem: grava sempre.
     */
    private boolean nothingToSave() {
        return Files.isRegularFile(currentFolder.resolve(BoardStorage.BOARD_FILE))
                && !images.hasPendingImages()
                && unchangedSinceBaseline();
    }

    /** O JSON do board principal agora é o da linha de base? */
    private boolean unchangedSinceBaseline() {
        return storage.serialize(navigation.getRoot()).equals(savedJson);
    }

    /** Logo antes de a tela trocar de board: guarda se, até aqui, nada tinha mudado desde a linha de base. */
    private void rememberIfUnchanged() {
        unchangedBeforeShow = unchangedSinceBaseline();
    }

    /**
     * Logo depois de a tela mostrar um board: se nada tinha mudado antes, o que mudou agora foi o app, não o
     * usuário, e a linha de base acompanha. O caso real: os cards de um board aninhado só são ajustados ao texto
     * (fonte e altura, {@link CardTextFitController}) quando ele aparece pela primeira vez, e um mapa gerado por
     * outra ferramenta, com cards pequenos demais, cresce nessa hora. Sem isto, abrir o mapa, olhar os boards de
     * dentro e apertar {@code Ctrl+S} regravaria o arquivo sem nenhuma edição. Se havia uma edição antes (o JSON
     * já era diferente), a linha de base não anda, e o salvar grava tudo, o ajuste junto.
     */
    private void absorbAutomaticChanges() {
        if (unchangedBeforeShow) {
            savedJson = storage.serialize(navigation.getRoot());
        }
    }

    /** Pede o nome da pasta do novo save (o seletor de arquivo serve só para escolher onde e como chamá-la). */
    public void saveAs() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Salvar board (será criada uma pasta com este nome)");
        startInCurrentLocation(chooser);
        // Com o mesmo nome da pasta atual o seletor "entraria" nela em vez de escolher um nome novo.
        chooser.setInitialFileName(currentFolder != null ? displayName() + " - cópia" : displayName());
        File file = saveAsDialog.show(chooser);
        if (file == null) {
            return;
        }
        // Grava sempre, mesmo sem mudanças: quem quer uma cópia (ou regravar o arquivo) usa o "Salvar como".
        Path folder = folderFrom(file.toPath());
        if (folder.equals(currentFolder)) {
            if (changedOnDisk()) {
                resolveConflict();
            } else {
                saveTo(folder);
            }
            return;
        }
        try {
            switch (BoardStorage.inspectTarget(folder)) {
                case OCCUPIED -> {
                    showMessage(Alert.AlertType.WARNING,
                            "A pasta \"" + folderName(folder) + "\" já existe e tem outros arquivos.",
                            "Escolha um nome novo para a pasta do board.");
                    return;
                }
                case EXISTING_SAVE -> {
                    if (!confirmReplace(folder)) {
                        return;
                    }
                }
                case FREE -> {
                }
            }
        } catch (IOException e) {
            showError("Não foi possível salvar o board.", e);
            return;
        }
        saveTo(folder);
    }

    private void saveTo(Path folder) {
        // Sempre o board principal: os boards aninhados são salvos dentro dele.
        Board board = navigation.getRoot();
        String previousName = board.getName();
        boolean sameFolder = folder.equals(currentFolder);
        if (!sameFolder) {
            board.setName(folderName(folder));
        }
        // Imagens copiadas antes do JSON: as inseridas desde o último salvamento e,
        // no "Salvar como", as do save atual.
        List<Path> imageSources = new ArrayList<>();
        if (currentFolder != null && !sameFolder) {
            imageSources.add(BoardImages.dirOf(currentFolder));
        }
        if (images.pendingImagesDir() != null) {
            imageSources.add(images.pendingImagesDir());
        }
        try {
            storage.save(board, folder, imageSources);
        } catch (IOException e) {
            board.setName(previousName);
            showError("Não foi possível salvar o board.", e);
            return;
        }
        currentFolder = folder;
        legacyFile = null;
        savedJson = storage.serialize(board); // a nova linha de base: o que acabou de ir para o arquivo
        hasSourceFile.set(true);
        rememberDisk(stampOf(folder.resolve(BoardStorage.BOARD_FILE)));
        images.saved(folder);
        updateTitle();
        removeUnusedImages(folder, board);
    }

    /**
     * Depois do JSON gravado: apaga de imagens/ o que nenhum card usa. "Usa" =
     * algum card da árvore inteira de boards, ou alguma foto do desfazer/refazer
     * (senão o Ctrl+Z traria de volta um card sem a imagem). Falhar aqui não
     * desfaz o salvamento: no pior caso sobra um arquivo, limpo no próximo.
     */
    private void removeUnusedImages(Path folder, Board root) {
        try {
            BoardImages.removeUnused(folder, ImageController.imagesInUse(root, history));
        } catch (IOException e) {
            System.err.println("Não foi possível limpar as imagens não usadas: " + e.getMessage());
        }
    }

    /** Exporta o board principal e todos os aninhados para um PDF navegável. */
    public void exportPdf() {
        boardView.requestFocus(); // conclui uma edição de texto em andamento
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exportar PDF");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF (*.pdf)", "*.pdf"));
        startInCurrentLocation(chooser);
        chooser.setInitialFileName(displayName() + ".pdf");
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }
        Path path = file.toPath();
        if (!path.getFileName().toString().toLowerCase().endsWith(".pdf")) {
            path = path.resolveSibling(path.getFileName() + ".pdf");
        }
        BoardRenderer renderer = renderer();
        try {
            new PdfExporter(renderer::render).export(navigation.getRoot(), path);
        } catch (IOException | RuntimeException e) {
            showError("Não foi possível exportar o PDF.", e);
        }
    }

    /**
     * Exporta para PNG só o board que está na tela (o principal ou um aninhado).
     * Não mexe no board nem na tela: seleção, posição, zoom e desfazer ficam como estão.
     */
    public void exportPng(PngExporter.Background background) {
        boardView.requestFocus(); // conclui uma edição de texto em andamento
        Board board = navigation.getCurrent();
        if (PngExporter.isEmpty(board)) {
            showMessage(Alert.AlertType.INFORMATION, "Este board está vazio.",
                    "Não há nada para exportar. Crie um card antes de exportar a imagem.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(background == PngExporter.Background.TRANSPARENT
                ? "Exportar PNG com fundo transparente" : "Exportar PNG");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Imagem PNG (*.png)", "*.png"));
        startInCurrentLocation(chooser);
        List<String> path = new ArrayList<>(navigation.pathNames());
        path.set(0, displayName()); // o nome do principal é o da pasta do save, como no PDF
        chooser.setInitialFileName(PngExporter.suggestedFileName(path));
        File file = exportDialog.show(chooser);
        if (file == null) {
            return;
        }
        BoardRenderer renderer = renderer();
        PngExporter exporter = new PngExporter((b, bounds, scale, bg) ->
                renderer.render(b, bounds, scale, bg == PngExporter.Background.TRANSPARENT));
        try {
            exporter.export(board, PngExporter.withPngExtension(file.toPath()), background);
        } catch (IOException | RuntimeException e) {
            showError("Não foi possível exportar o PNG.", e);
        }
    }

    /**
     * Exporta para SVG (vetorial) só o board que está na tela, como o PNG: mesmo
     * nome sugerido, mesmas opções de fundo, mesmo aviso de board vazio. O
     * arquivo é escrito a partir do modelo ({@link SvgExporter}); o texto é medido
     * com a fonte da tela e as imagens vêm da mesma pasta que a tela usa (a do
     * save ou a temporária de um board ainda não salvo). Não mexe no board nem na tela.
     */
    public void exportSvg(PngExporter.Background background) {
        boardView.requestFocus(); // conclui uma edição de texto em andamento
        Board board = navigation.getCurrent();
        if (PngExporter.isEmpty(board)) {
            showMessage(Alert.AlertType.INFORMATION, "Este board está vazio.",
                    "Não há nada para exportar. Crie um card antes de exportar a imagem.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(background == PngExporter.Background.TRANSPARENT
                ? "Exportar SVG com fundo transparente" : "Exportar SVG");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Imagem SVG (*.svg)", "*.svg"));
        startInCurrentLocation(chooser);
        List<String> path = new ArrayList<>(navigation.pathNames());
        path.set(0, displayName()); // o nome do principal é o da pasta do save, como no PDF e no PNG
        chooser.setInitialFileName(SvgExporter.suggestedFileName(path));
        File file = exportDialog.show(chooser);
        if (file == null) {
            return;
        }
        SvgExporter exporter = new SvgExporter(new ScreenTextMetrics(), this::readImage,
                BoardTree.ids(navigation.getRoot())::contains);
        try {
            exporter.export(board, String.join(" › ", path), SvgExporter.withSvgExtension(file.toPath()), background);
        } catch (IOException | RuntimeException e) {
            showError("Não foi possível exportar o SVG.", e);
        }
    }

    /** Arquivo de imagem de um card, das mesmas pastas que a tela usa; {@code null} se não existe. */
    private byte[] readImage(String fileName) throws IOException {
        Path file = BoardImages.find(fileName, images.searchDirs()).orElse(null);
        return file == null ? null : Files.readAllBytes(file);
    }

    /** Mostra um diálogo de salvar (exportações PNG e SVG, "Salvar como") e devolve o arquivo escolhido ou {@code null}. */
    @FunctionalInterface
    public interface ExportDialog {
        File show(FileChooser chooser);
    }

    /**
     * Troca o diálogo de salvar das exportações PNG e SVG. Só para os roteiros de
     * teste de interface: eles não podem usar o diálogo nativo do sistema (nada de
     * mouse/teclado do sistema), então conferem o seletor montado e devolvem um arquivo.
     */
    public void setExportDialog(ExportDialog dialog) {
        this.exportDialog = dialog == null ? chooser -> chooser.showSaveDialog(stage) : dialog;
    }

    /**
     * Troca o diálogo do "Salvar como" (o mesmo tipo do das exportações). Só para os roteiros de teste, pelo
     * mesmo motivo de {@link #setExportDialog}: devolver um arquivo (ou {@code null}, que cancela) no lugar de
     * abrir o seletor nativo.
     */
    public void setSaveAsDialog(ExportDialog dialog) {
        this.saveAsDialog = dialog == null ? chooser -> chooser.showSaveDialog(stage) : dialog;
    }

    /** As imagens do board (usado pelos roteiros de teste, que simulam uma imagem inserida e ainda não salva). */
    ImageController getImages() {
        return images;
    }

    private void showBoard(Board board, Path folder, Path legacy, String stamp) {
        presentation.stop(); // um board novo ou aberto não pode aparecer dentro da apresentação
        history.clear();
        images.reset(folder); // antes de criar os cards: eles carregam as imagens desta pasta
        navigation.openRoot(board);
        activeTool.set(Tool.SELECT);
        fileShown(board, folder, legacy, stamp);
    }

    /** O board que acabou de ir para a tela passa a ser o do arquivo aberto. */
    private void fileShown(Board board, Path folder, Path legacy, String stamp) {
        currentFolder = folder;
        legacyFile = legacy;
        hasSourceFile.set(sourceFile() != null);
        rememberDisk(stamp);
        savedJson = storage.serialize(board); // a linha de base do "Salvar": o board como acabou de ser aberto
        updateTitle();
    }

    /** O arquivo agora é este: a faixa sai, e uma mudança ignorada antes não vale mais. */
    private void rememberDisk(String stamp) {
        diskStamp = stamp;
        ignoredStamp = null;
        window.getDiskBanner().setVisible(false);
    }

    private void updateTitle() {
        String name = legacyFile != null ? legacyFile.getFileName().toString() : displayName();
        stage.setTitle(name + " — " + APP_NAME);
    }

    /** Nome do board para o usuário: o da pasta do save, o do .json antigo (sem extensão) ou o do board. */
    private String displayName() {
        if (currentFolder != null) {
            return folderName(currentFolder);
        }
        if (legacyFile != null) {
            return stripExtension(legacyFile.getFileName().toString());
        }
        return navigation.getRoot().getName();
    }

    /** Abre os seletores ao lado do save atual (a pasta que contém a pasta do board, ou o .json antigo). */
    private void startInCurrentLocation(FileChooser chooser) {
        Path base = currentFolder != null ? currentFolder : legacyFile != null ? legacyFile.toAbsolutePath() : null;
        Path directory = base == null ? null : base.getParent();
        if (directory != null && Files.isDirectory(directory)) {
            chooser.setInitialDirectory(directory.toFile());
        }
    }

    private boolean confirmReplace(Path folder) {
        ButtonType replace = new ButtonType("Substituir", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "O board que está lá será substituído por este.", replace, cancel);
        alert.initOwner(stage);
        alert.setTitle(APP_NAME);
        alert.setHeaderText("Já existe um board salvo em \"" + folderName(folder) + "\".");
        return alert.showAndWait().filter(button -> button == replace).isPresent();
    }

    /** "Sobre": a versão do app e o que cada uma trouxe ({@link AppVersion}). */
    private void showAbout() {
        ButtonType close = new ButtonType("Fechar", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.INFORMATION, "", close);
        alert.initOwner(stage);
        alert.setTitle("Sobre o " + APP_NAME);
        alert.setHeaderText(APP_NAME + " " + AppVersion.current());
        alert.getDialogPane().getStylesheets().addAll(stage.getScene().getStylesheets());
        alert.getDialogPane().setContent(new AboutContent(AppVersion.HISTORY));
        alert.showAndWait();
    }

    /** Troca a janela "Sobre". Só para os roteiros de teste (ela travaria o teste). */
    void setAboutDialog(Runnable dialog) {
        this.aboutDialog = dialog == null ? this::showAbout : dialog;
    }

    /** O que fazer no "Salvar" quando o arquivo mudou por fora. */
    enum Conflict { RELOAD, OVERWRITE, SAVE_COPY, CANCEL }

    /** A pergunta do conflito; {@code unsaved} diz se há alteração na tela que o "Recarregar" descartaria. */
    @FunctionalInterface
    interface ConflictDialog {
        Conflict ask(boolean unsaved);
    }

    /** Troca a pergunta do conflito. Só para os roteiros de teste (o diálogo travaria o teste). */
    void setConflictDialog(ConflictDialog dialog) {
        this.conflictDialog = dialog == null ? this::askAboutConflict : dialog;
    }

    private Conflict askAboutConflict(boolean unsaved) {
        ButtonType reload = new ButtonType("Recarregar", ButtonBar.ButtonData.OTHER);
        ButtonType overwrite = new ButtonType("Sobrescrever", ButtonBar.ButtonData.OTHER);
        ButtonType copy = new ButtonType("Salvar como cópia...", ButtonBar.ButtonData.OTHER);
        ButtonType cancel = new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.WARNING, unsaved
                ? "Recarregar descarta o que você mudou aqui. Sobrescrever apaga o que foi mudado por fora. "
                        + "Salvar como cópia guarda os dois."
                : "Você não mudou nada aqui. Recarregar mostra a versão do disco. Sobrescrever volta o arquivo "
                        + "para a versão que está na tela.",
                reload, overwrite, copy, cancel);
        alert.initOwner(stage);
        alert.setTitle(APP_NAME);
        alert.setHeaderText("O arquivo mudou no disco desde que você o abriu ou salvou.");
        alert.getDialogPane().setMinWidth(560);
        for (ButtonType type : alert.getButtonTypes()) {
            Button button = (Button) alert.getDialogPane().lookupButton(type);
            ButtonBar.setButtonUniformSize(button, false); // senão os rótulos curtos esticam e os longos cortam
            button.setDefaultButton(type == cancel); // Enter cancela: nada se perde sem um clique de propósito
        }
        ButtonType chosen = alert.showAndWait().orElse(cancel);
        if (chosen == reload) {
            return Conflict.RELOAD;
        }
        if (chosen == overwrite) {
            return Conflict.OVERWRITE;
        }
        return chosen == copy ? Conflict.SAVE_COPY : Conflict.CANCEL;
    }

    private boolean askToDiscard() {
        ButtonType discard = new ButtonType("Recarregar e descartar", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Recarregar o board do disco descarta o que você mudou desde a última vez que salvou.",
                discard, cancel);
        alert.initOwner(stage);
        alert.setTitle(APP_NAME);
        alert.setHeaderText("Há alterações não salvas.");
        // Enter cancela: descartar tem de ser um clique de propósito.
        ((Button) alert.getDialogPane().lookupButton(discard)).setDefaultButton(false);
        ((Button) alert.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        return alert.showAndWait().filter(button -> button == discard).isPresent();
    }

    /** Troca a pergunta de descartar alterações. Só para os roteiros de teste (o diálogo travaria o teste). */
    void setDiscardDialog(BooleanSupplier dialog) {
        this.discardDialog = dialog == null ? this::askToDiscard : dialog;
    }

    /** Troca quem mostra os erros do "Recarregar". Só para os roteiros de teste, pelo mesmo motivo. */
    void setErrorReporter(BiConsumer<String, Exception> reporter) {
        this.errorReporter = reporter;
    }

    private void showError(String header, Exception e) {
        showMessage(Alert.AlertType.ERROR, header, e.getMessage());
    }

    private void showMessage(Alert.AlertType type, String header, String content) {
        Alert alert = new Alert(type);
        alert.initOwner(stage);
        alert.setTitle(APP_NAME);
        alert.setHeaderText(header);
        alert.setContentText(content);
        alert.showAndWait();
    }

    /** A pasta do save a partir do que o usuário digitou: um ".json" no fim não faz parte do nome. */
    private static Path folderFrom(Path chosen) {
        String name = chosen.getFileName().toString();
        if (name.length() > ".json".length() && name.toLowerCase().endsWith(".json")) {
            chosen = chosen.resolveSibling(name.substring(0, name.length() - ".json".length()));
        }
        return chosen.toAbsolutePath().normalize();
    }

    private static String folderName(Path folder) {
        return folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
