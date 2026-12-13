package com.danilo.boardvisual.model;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O histórico de versões do app: bem formado, em ordem e com o mesmo número do {@code pom.xml}. */
class AppVersionTest {

    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static int[] parts(String number) {
        assertTrue(number.matches("\\d+\\.\\d+\\.\\d+"), "MAIOR.MENOR.CORREÇÃO: " + number);
        return Arrays.stream(number.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }

    @Test
    void theCurrentVersionIsTheNewestOne() {
        assertEquals(AppVersion.HISTORY.get(0).number(), AppVersion.current());
    }

    @Test
    void theHistoryGoesFromTheNewestToTheOldestAndEveryVersionSaysWhatChanged() {
        List<AppVersion.Release> history = AppVersion.HISTORY;
        for (int i = 0; i < history.size(); i++) {
            AppVersion.Release release = history.get(i);
            assertFalse(release.changes().isEmpty(), release.number());
            release.changes().forEach(change -> assertFalse(change.isBlank(), release.number()));
            LocalDate date = LocalDate.parse(release.date(), DAY);
            if (i > 0) {
                AppVersion.Release newer = history.get(i - 1);
                assertTrue(Arrays.compare(parts(newer.number()), parts(release.number())) > 0,
                        newer.number() + " vem antes de " + release.number());
                assertFalse(date.isAfter(LocalDate.parse(newer.date(), DAY)), release.date());
            }
        }
    }

    @Test
    void thePomHasTheSameVersion() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8);
        Matcher version = Pattern.compile("<artifactId>BoardVisual</artifactId>\\s*<version>([^<]+)</version>")
                .matcher(pom);
        assertTrue(version.find(), "o pom.xml tem a versão do projeto");
        assertEquals(AppVersion.current(), version.group(1),
                "ao registrar uma versão nova em AppVersion, atualize o <version> do pom.xml");
    }
}
