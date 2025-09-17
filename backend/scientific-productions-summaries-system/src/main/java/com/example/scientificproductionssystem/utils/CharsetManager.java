package com.example.scientificproductionssystem.utils;
import org.mozilla.universalchardet.UniversalDetector;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

public class CharsetManager {

    public static String convertToUtf8(String str) {
        if (str == null) return null;
        if (str.matches(".*[Ã¢â€šÂ¢ï¿½].*")) {
            try {
                return new String(str.getBytes("ISO-8859-1"), StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new IllegalArgumentException("Error on converting string to UTF-8");
            }
        }
        return str;
    }

    /**
     * Remove acentos e caracteres diacríticos de uma string.
     * Ex: "Zimbrão" → "Zimbrao"
     */
    public static String removerAcentos(String texto) {
        if (texto == null) return null;

        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}", "");
    }
}
