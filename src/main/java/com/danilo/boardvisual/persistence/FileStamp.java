package com.danilo.boardvisual.persistence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A "impressão digital" do conteúdo de um arquivo (SHA-256): dois momentos com os mesmos bytes dão a mesma
 * impressão, e qualquer mudança dá outra. É como o app percebe que o {@code board.json} aberto foi mudado por
 * fora; a data do arquivo não serve (copiar e sincronizar a mudam sem mudar o conteúdo).
 */
public final class FileStamp {

    private FileStamp() {
    }

    public static String of(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Todo Java tem SHA-256", e);
        }
    }
}
