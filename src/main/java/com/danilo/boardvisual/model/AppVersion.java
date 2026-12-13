package com.danilo.boardvisual.model;

import java.util.List;

/**
 * A versão do app e o que cada uma trouxe, mostrada em <b>Sobre</b>. É o rastreio das melhorias.
 *
 * <p><b>A cada melhoria</b>, acrescentar uma versão no <b>começo</b> de {@link #HISTORY} e pôr o mesmo número no
 * {@code <version>} do {@code pom.xml} (um teste confere). Numeração {@code MAIOR.MENOR.CORREÇÃO}: sobe o MENOR
 * quando o app ganha uma função, a CORREÇÃO quando só conserta defeito.
 */
public final class AppVersion {

    /** Uma versão: o número, o dia (dd/mm/aaaa) e o que mudou, em frases curtas para quem usa o app. */
    public record Release(String number, String date, List<String> changes) {
    }

    /** Todas as versões, da mais nova para a mais antiga. */
    public static final List<Release> HISTORY = List.of(
            new Release("1.3.0", "13/12/2026", List.of(
                    "Recarregar do disco (Ctrl+R).",
                    "Aviso quando o arquivo muda por fora: pergunta ao salvar e faixa ao voltar para a janela.",
                    "Menu Sobre, com a versão e as novidades.")),
            new Release("1.2.0", "13/11/2026", List.of(
                    "Setas de e para seções.",
                    "Salvar sem mudanças não regrava o arquivo.",
                    "Itens do painel de lista quebram de linha.")),
            new Release("1.1.0", "05/11/2026", List.of(
                    "Save em pasta, imagens nos cards e links (para sites e entre boards).",
                    "Seções, travar card, ordem de empilhamento, texto e estilos nas setas.",
                    "Copiar e colar entre boards, busca, zoom para caber tudo e modo apresentação.",
                    "Exportar PNG e SVG.")),
            new Release("1.0.0", "21/09/2026", List.of(
                    "Cards, setas, seleção, desfazer e boards aninhados.",
                    "Painéis flutuantes, linhas guia, redimensionar e fonte automática.",
                    "Exportar PDF navegável.")));

    private AppVersion() {
    }

    /** A versão deste app: a primeira de {@link #HISTORY}. */
    public static String current() {
        return HISTORY.get(0).number();
    }
}
