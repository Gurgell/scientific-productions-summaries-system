package com.example.scientificproductionssystem.algo;

public class Algorithm {

    public static int levenshtein(String str1, String str2) {
        int len1 = str1.length();
        int len2 = str2.length();

        // Criar matriz de distâncias
        int[][] dp = new int[len1 + 1][len2 + 1];

        // Inicializar a primeira linha e coluna da matriz
        for (int i = 0; i <= len1; i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= len2; j++) {
            dp[0][j] = j;
        }

        // Preencher a matriz com os custos das operações
        for (int i = 1; i <= len1; i++) {
            for (int j = 1; j <= len2; j++) {
                int cost = (str1.charAt(i - 1) == str2.charAt(j - 1)) ? 0 : 1;

                dp[i][j] = Math.min(
                        Math.min(dp[i - 1][j] + 1,     // Remoção
                                dp[i][j - 1] + 1),    // Inserção
                        dp[i - 1][j - 1] + cost);  // Substituição
            }
        }

        // Retorna a distância de Levenshtein calculada
        return dp[len1][len2];
    }

    public static double jaroWinkler(String s1, String s2) {
        double jaroDistance = jaroSimilarity(s1, s2);

        // Coeficiente de ajuste de Jaro-Winkler
        int prefixLength = commonPrefixLength(s1, s2);
        double scalingFactor = 0.1; // Valor padrão recomendado

        return jaroDistance + (prefixLength * scalingFactor * (1 - jaroDistance));
    }

    private static double jaroSimilarity(String s1, String s2) {
        if (s1.equals(s2)) return 1.0;

        int len1 = s1.length();
        int len2 = s2.length();

        int matchDistance = Math.max(len1, len2) / 2 - 1;

        boolean[] s1Matches = new boolean[len1];
        boolean[] s2Matches = new boolean[len2];

        int matches = 0;
        int transpositions = 0;

        // Contar caracteres correspondentes
        for (int i = 0; i < len1; i++) {
            int start = Math.max(0, i - matchDistance);
            int end = Math.min(i + matchDistance + 1, len2);

            for (int j = start; j < end; j++) {
                if (!s2Matches[j] && s1.charAt(i) == s2.charAt(j)) {
                    s1Matches[i] = true;
                    s2Matches[j] = true;
                    matches++;
                    break;
                }
            }
        }

        if (matches == 0) return 0.0;

        // Contar transposições
        int k = 0;
        for (int i = 0; i < len1; i++) {
            if (s1Matches[i]) {
                while (!s2Matches[k]) k++;
                if (s1.charAt(i) != s2.charAt(k)) transpositions++;
                k++;
            }
        }

        transpositions /= 2;

        return ((matches / (double) len1) +
                (matches / (double) len2) +
                ((matches - transpositions) / (double) matches)) / 3.0;
    }

    private static int commonPrefixLength(String s1, String s2) {
        int maxPrefixLength = 4;
        int n = Math.min(s1.length(), s2.length());
        int count = 0;

        for (int i = 0; i < Math.min(maxPrefixLength, n); i++) {
            if (s1.charAt(i) == s2.charAt(i)) {
                count++;
            } else {
                break;
            }
        }
        return count;
    }

}
