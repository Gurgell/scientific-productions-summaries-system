package com.example.scientificproductionssystem.services;

import com.example.scientificproductionssystem.algo.Algorithm;
import com.example.scientificproductionssystem.dto.GraphDTO;
import com.example.scientificproductionssystem.model.Institute;
import com.example.scientificproductionssystem.model.QuoteName;
import com.example.scientificproductionssystem.model.Researcher;
import com.example.scientificproductionssystem.model.Work;
import com.example.scientificproductionssystem.model.enums.DesiredWorkType;
import com.example.scientificproductionssystem.model.worktypes.Article;
import com.example.scientificproductionssystem.model.worktypes.Book;
import com.example.scientificproductionssystem.repositories.InstituteRepository;
import com.example.scientificproductionssystem.repositories.ResearcherRepository;

import com.example.scientificproductionssystem.utils.CharsetManager;
import com.example.scientificproductionssystem.utils.ExcelExporter;
import org.jgrapht.Graph;

import org.jgrapht.graph.DefaultUndirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;


import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;



@Service
public class GraphService {

    private static final Logger logger = LoggerFactory.getLogger(GraphService.class);

    @Autowired
    private ResearcherRepository researcherRepository;

    @Autowired
    private InstituteRepository instituteRepository;

    private int total;
    private List<String[]> matches;

    //private static final double SIMILARITY_THRESHOLD = 0.25;

    /*
     * Retorna um grafo (cada aresta do grafo representa trabalhos em comum) baseado nos filtros passados por parâmetros:
     * Se for passado institute, então o grafo será baseado nos institutos
     * Se for researcher, o grafo será criado baseado nos pesquisadores
     */
    public GraphDTO buildGraph(List<Long> researchersId, String productionType, String vertexType, String stringAlgorithm, double threshold){

        // Buscando os pesquisadores pelos ids informados pelo usuário, caso não informe, busca todos da base
        List<Researcher> researchers;
        if (researchersId != null){
            researchers = researcherRepository.findAllById(researchersId);
        }else {
            researchers = researcherRepository.findAll();
        }

        // Setando o filtro para o tipo de trabalho que o usuário deseja (livros ou artigos)
        DesiredWorkType workType = null;
        switch (productionType.toUpperCase()){
            case "ARTICLE": workType = DesiredWorkType.ARTICLE; break;
            case "BOOK": workType = DesiredWorkType.BOOK; break;
            default: break;
        }

        if (vertexType.equals("institute")) return convertInstituteGraphToJson(buildInstitutesGraph(researchers, Optional.ofNullable(workType)));

        // BASTA COMENTAR O TRECHO ABAIXO DEPOIS DAS ANALISES
        if (stringAlgorithm.contains("jaro-winkler")) {
            for (double i = 0.50; i < 1; i += 0.01) {
                if (i == threshold) continue;
                buildResearchersGraph(researchers, Optional.ofNullable(workType), stringAlgorithm, i);
            }
        } else if (stringAlgorithm.contains("levenshtein")){
            for (int i = 0; i < 15; i++) {
                if (i == threshold) continue;
                buildResearchersGraph(researchers, Optional.ofNullable(workType), stringAlgorithm, i);
            }
        }

        return convertResearcherGraphToJson(buildResearchersGraph(researchers, Optional.ofNullable(workType), stringAlgorithm, threshold));

    }

    public Graph<Institute, DefaultWeightedEdge> buildInstitutesGraph(List<Researcher> researchers, Optional<DesiredWorkType> workType) {
        Graph<Institute, DefaultWeightedEdge> graph = new DefaultUndirectedWeightedGraph<>(DefaultWeightedEdge.class);

        List<Institute> institutes = instituteRepository.findAllByResearchers(researchers);

        for (Institute institute : institutes) {
            graph.addVertex(institute);
        }

        Set<Researcher> processedResearchers = new HashSet<>();

        for (Institute institute : institutes) {
            for (Researcher researcher : institute.getResearchers()) {
                if (researcher != null && researcher.getWorks() != null) {
                    for (Work work : researcher.getWorks()) {
                        if (workType.isPresent()) {
                            if (workType.get() == DesiredWorkType.ARTICLE && work.getClass() != Article.class) continue;
                            if (workType.get() == DesiredWorkType.BOOK && work.getClass() != Book.class) continue;
                        }

                        for (QuoteName quoteName : work.getQuoteNames()) {
                            List<Researcher> connectedResearchers = researchers.stream()
                                    .filter(r -> !processedResearchers.contains(r)) // Excluir pesquisadores já processados
                                    .filter(r -> !r.getInstitute().equals(institute)) // Excluir o próprio instituto
                                    .filter(r -> r.getAvailableQuoteNames() != null && r.getAvailableQuoteNames().contains(quoteName.getName()))
                                    .collect(Collectors.toList());

                            connectedResearchers.forEach(cr -> logger.info("Instituto atual: " + institute.getName() + " Pesquisador atual: " + researcher.getName() + " | Nome do pesquisador: " + cr.getName() + " Instituto achado: " + cr.getInstitute().getName()));

                            for (Researcher connectedResearcher : connectedResearchers) {
                                Institute connectedInstitute = connectedResearcher.getInstitute();
                                if (graph.containsVertex(connectedInstitute)) {
                                    DefaultWeightedEdge edge = graph.getEdge(institute, connectedInstitute);
                                    if (edge == null) {
                                        edge = graph.addEdge(institute, connectedInstitute);
                                        graph.setEdgeWeight(edge, 1);
                                    } else {
                                        double currentWeight = graph.getEdgeWeight(edge);
                                        graph.setEdgeWeight(edge, currentWeight + 1);
                                    }
                                }
                            }
                        }
                    }
                }
                processedResearchers.add(researcher); // Adicionar pesquisador atual ao conjunto de processados
            }
        }

        return graph;
    }

    public Graph<Researcher, DefaultWeightedEdge> buildResearchersGraph(List<Researcher> researchers, Optional<DesiredWorkType> workType, String stringAlgorithm, double threshold) {
        Graph<Researcher, DefaultWeightedEdge> graph = new DefaultUndirectedWeightedGraph<>(DefaultWeightedEdge.class);

        matches = new ArrayList<>();

        // Itera por cada pesquisador e adiciona no grafo
        for (Researcher researcher : researchers) {
            graph.addVertex(researcher);
        }

        int numResearchers = researchers.size();

        for (int i = 0; i < numResearchers; i++) {
            Researcher researcher = researchers.get(i);
            if (researcher != null && researcher.getWorks() != null) {
                // Iterando por cada trabalho do pesquisador
                for (Work work : researcher.getWorks()) {
                    if (workType.isPresent()) {
                        if (workType.get() == DesiredWorkType.ARTICLE && work.getClass() != Article.class) continue;
                        if (workType.get() == DesiredWorkType.BOOK && work.getClass() != Book.class) continue;
                    }

                    // Iterando por cada nome de citação do trabalho do pesquisador
                    for (QuoteName quoteName : work.getQuoteNames()) {
                        List<Researcher> remainingResearchers = researchers.subList(i + 1, numResearchers);
                        Researcher connectedResearcher;


                        connectedResearcher = findResearcherByAlgorithm(
                                quoteName.getName(),
                                remainingResearchers.stream().filter(r -> r != null).collect(Collectors.toList()),
                                work,
                                researcher,
                                threshold,
                                stringAlgorithm
                        );


                        if (graph.containsVertex(connectedResearcher)) {
                            DefaultWeightedEdge edge = graph.getEdge(researcher, connectedResearcher);
                            if (edge == null) {
                                edge = graph.addEdge(researcher, connectedResearcher);
                                graph.setEdgeWeight(edge, 1);
                            } else {
                                double currentWeight = graph.getEdgeWeight(edge);
                                graph.setEdgeWeight(edge, currentWeight + 1);
                            }
                        }
                    }
                }
            }
        }

        try {
            String outputPath = "backend/scientific-productions-summaries-system/src/main/resources/matches_" + stringAlgorithm + "_" + threshold + ".xlsx";
            ExcelExporter.exportMatchesToExcel(matches, outputPath);
            logger.info("Planilha salva com sucesso em: " + outputPath);
        } catch (IOException e) {
            logger.error("Erro ao salvar a planilha de resultados", e);
        }
        total = 0;
        return graph;
    }

    private Researcher findResearcherByAlgorithm(String workQuoteName, List<Researcher> remainingResearchers, Work work,
                                                 Researcher curriculumAuthor, double threshold, String algorithm) {

        return switch (algorithm) {
            case "jaro-winkler (e0)" ->
                    findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE0(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            case "jaro-winkler (e1)" ->
                    findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE1(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            case "jaro-winkler (e2)" ->
                    findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE2(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            case "levenshtein (e0)" ->
                    findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE0(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            case "levenshtein (e1)" ->
                    findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE1(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            case "levenshtein (e2)" ->
                    findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE2(workQuoteName,
                            remainingResearchers, work,
                            curriculumAuthor, threshold);
            default -> findResearchersByQuoteName(
                    workQuoteName,
                    remainingResearchers,
                    work,
                    curriculumAuthor);
        };
    }

    /*  JARO-WINKLER — E0
        Este metodo apenas compara o nome de citação vs nome do pesquisador.
        Não há pré processamento algum, apenas o algoritmo puro
     */
    private Researcher findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE0(
            String workQuoteName, List<Researcher> remainingResearchers, Work work,
            Researcher curriculumAuthor, double threshold) {

        Researcher none = new Researcher();
        if (remainingResearchers == null) return none;

        for (Researcher r : remainingResearchers) {
            if (r == null) continue;

            // (apenas sua contagem)
            String qs = r.getAvailableQuoteNames();
            if (qs != null) {
                for (String ignored : qs.split(";")) total++;
            }

            double score = Algorithm.jaroWinkler(r.getName(), workQuoteName);
            if (score >= threshold) {
                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(r, truth) ? "TP" : "FP";

                matches.add(new String[]{
                        curriculumAuthor.getName(), title, String.valueOf(work.getYear()),
                        workQuoteName, r.getName(), "N/A", String.valueOf(score), label
                });
                return r;
            }
        }
        return none;
    }


    /*  JARO-WINKLER — E1
        Converte nome de citação e nome do pesquisador para UTF-8 e minúsculas.
        Remove acentos dos dois
     */
    private Researcher findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE1(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
        Researcher matchedResearcher = new Researcher();

        // Iterando por cada pesquisador que ainda não foi comparado anteriormente
        for (Researcher researcher : remainingResearchers) {

            // Buscando os nomes de citação do pesquisador atual
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
                for (String nomeCitacao : nomesCitacao) {
                    total += 1;
                }
            }

            // Padronizando os nomes de citação para utf8 (caso não seja)
            //String nomeCitacaoConvertido = CharsetManager.convertToUtf8(nomeCitacao.toLowerCase());
            String nomeCitacaoTrabalhoConvertido = CharsetManager.convertToUtf8(workQuoteName.toLowerCase());

            Double jaroWinklerScore = Algorithm.jaroWinkler(CharsetManager.removerAcentos(researcher.getName()), CharsetManager.removerAcentos(nomeCitacaoTrabalhoConvertido));
            //double jaroWinklerScore = PreProcessamentoNome.compararCitacaoVsPesquisador(workQuoteName, researcher.getName());

            // Threshold 0.97 recommended
            if (jaroWinklerScore >= threshold){
                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(researcher, truth) ? "TP" : "FP";

                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(jaroWinklerScore),
                        label
                };

                matches.add(row);

                return researcher;

            }
        }

        return matchedResearcher;
    }

    /*  JARO-WINKLER — E2
        gera variações para os nomes de citação (leftVariants) e nome dos pesquisadores (rightVariants)
        Compara todas variações uma por uma e se o melhor score dessa comparação for maior que o threshold, retorna este pesquisador
     */
    private Researcher findResearchersByQuoteNameWithJaroWinklerComparedByResearcherNameE2(
            String workQuoteName,
            List<Researcher> remainingResearchers,
            Work work,
            Researcher curriculumAuthor,
            double threshold
    ) {
        Researcher matchedResearcher = new Researcher();

        // Pré-calcula variações da CITAÇÃO
        List<String> leftVariants = citationVariants(workQuoteName);

        // Itera candidatos
        for (Researcher researcher : remainingResearchers) {
            // (mantém sua contagem "total" como no E1)
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
                for (String nomeCitacao : nomesCitacao) total += 1;
            }

            // Variações do NOME do pesquisador
            List<String> rightVariants = personVariants(researcher.getName());

            // Melhor score entre todas as combinações L x R
            double best = 0.0;
            for (String l : leftVariants) {
                for (String r : rightVariants) {
                    double s = Algorithm.jaroWinkler(
                            CharsetManager.removerAcentos(l),
                            CharsetManager.removerAcentos(r)
                    );
                    if (s > best) best = s;
                }
            }

            if (best >= threshold) {
                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(researcher, truth) ? "TP" : "FP";


                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(best),
                        label
                };
                matches.add(row);
                return researcher;
            }
        }
        return matchedResearcher;
    }

    /**
     * Normaliza um nome/frase para comparação:
     * - Converte para minúsculas
     * - Remove acentos (NFD -> remove \p{M}+)
     * - Remove pontuações [.,;:()[]{}], troca "-" e "/" por espaço
     * - Colapsa múltiplos espaços em um único
     * - Remove partículas comuns em PT-BR ("da", "de", "do", "das", "dos", "e")
     *
     * @param s String de entrada (pode ser null)
     * @return String normalizada (nunca null). Ex.: "José da Silva-Junior" -> "jose silva junior"
     */
    private static String normBasic(String s) {
        if (s == null) return "";
        String t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase()
                .replaceAll("[.,;:()\\[\\]{}]", " ")
                .replace("-", " ")
                .replace("/", " ")
                .replaceAll("\\s+", " ")
                .trim();
        for (String p : new String[]{" da ", " de ", " do ", " das ", " dos ", " e "}) t = t.replace(p, " ");
        return t.trim().replaceAll(" +", " ");
    }

    /**
     * Quebra uma string em tokens (palavras) já normalizados por {@link #normBasic(String)}.
     *
     * @param s String original (pode ser null)
     * @return Array de tokens; se vazio/nulo, retorna array de comprimento 0.
     */
    private static String[] toks(String s) {
        String n = normBasic(s);
        return n.isEmpty() ? new String[0] : n.split(" ");
    }

    /**
     * Retorna o último sobrenome de um nome completo (após normalização e split por espaços).
     *
     * @param fullName Nome completo (pode ser null)
     * @return Último token; se não houver tokens, retorna "".
     * Ex.: "Maria Fernanda de Souza" -> "souza"
     */
    private static String lastSurname(String fullName) {
        String[] t = toks(fullName);
        return t.length == 0 ? "" : t[t.length - 1];
    }

    /**
     * Retorna a junção dos dois últimos sobrenomes, quando houver, senão retorna apenas o último.
     *
     * @param fullName Nome completo (pode ser null)
     * @return "penúltimo último" ou apenas "último" se houver só um; "" se não houver tokens.
     * Ex.: "João Pedro da Silva Junior" -> "silva junior"
     */
    private static String lastTwoSurnames(String fullName) {
        String[] t = toks(fullName);
        if (t.length >= 2) return t[t.length - 2] + " " + t[t.length - 1];
        return lastSurname(fullName);
    }

    /**
     * Gera as iniciais (letras iniciais) de todos os tokens ANTES do último sobrenome.
     * Não inclui o último token (o sobrenome). As iniciais são separadas por espaço.
     *
     * @param fullName Nome completo (pode ser null)
     * @return Iniciais separadas por espaço ou "" se não houver pelo menos 2 tokens.
     * Ex.: "Ana Beatriz Costa" -> "a b"
     */
    private static String initialsBeforeSurname(String fullName) {
        String[] t = toks(fullName);
        if (t.length <= 1) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length - 1; i++) if (!t[i].isBlank()) sb.append(t[i].charAt(0)).append(" ");
        return sb.toString().trim();
    }

    /**
     * Cria variações canônicas do NOME COMPLETO de um pesquisador para aumentar o recall.
     * Variações geradas:
     *  - Nome completo normalizado (normBasic)
     *  - "sobrenome I I" (sobrenome + iniciais com espaço), se possível
     *  - "sobrenome II"  (sobrenome + iniciais coladas), se possível
     *  - Dois últimos sobrenomes (quando houver)
     *
     * @param fullName Nome completo do pesquisador (pode ser null)
     * @return Lista de variações únicas (ordem preservada), sem vazios.
     * Ex.: "Maria Fernanda de Souza Lima" -> ["maria fernanda souza lima", "lima m f", "lima mf", "souza lima"]
     */
    private static List<String> personVariants(String fullName) {
        String full  = normBasic(fullName);
        String sn1   = lastSurname(fullName);
        String sn2   = lastTwoSurnames(fullName);
        String inits = initialsBeforeSurname(fullName);

        List<String> out = new ArrayList<>();
        out.add(full); // nome completo normalizado
        if (!sn1.isBlank() && !inits.isBlank()) {
            out.add((sn1 + " " + inits).trim());                 // "sobrenome I I"
            out.add((sn1 + " " + inits.replace(" ","")).trim()); // "sobrenome II"
        }
        // Opcional (aumenta recall): dois últimos sobrenomes
        out.add(sn2);

        return out.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
    }

    /**
     * Cria variações do NOME DE CITAÇÃO (ex.: "SANTOS, J. P." ou "J P SANTOS") sem classe auxiliar.
     * Regras:
     *  - Sempre inclui a forma "raw" normalizada (normBasic do original)
     *  - Se formato "SOBRENOME, I.I.I.": extrai sobrenome e iniciais; gera "sobrenome I I" e "sobrenome II"
     *  - Se formato "I I SOBRENOME": usa os tokens para montar iniciais e sobrenome idem acima
     *  - Remove duplicatas e vazios, preservando a ordem
     *
     * @param citation String do nome de citação (pode ser null)
     * @return Lista de variações únicas e não vazias.
     * Exemplos:
     *   - "SANTOS, J.P."     -> ["santos jp", "santos j p", "santos jp"]
     *   - "J P Santos"       -> ["j p santos", "santos j p", "santos jp"]
     */
    private static List<String> citationVariants(String citation) {
        String original = (citation == null) ? "" : citation;

        // "raw" como no original: normalizado por normBasic
        String raw = normBasic(original);

        String surname = "";
        String initialsSpaced = "";
        String initialsJoined = "";

        if (original.contains(",")) {
            // Caso "SOBRENOME, I.I.I."
            String[] parts = original.split(",", 2);
            surname = normBasic(parts[0]); // já remove acentos e normaliza

            String right = (parts.length > 1) ? parts[1] : "";
            // troca pontos por espaço, lowercase, remove não [a-z ], colapsa espaços
            right = right.replace(".", " ")
                    .toLowerCase()
                    .replaceAll("[^a-z ]", " ")
                    .replaceAll("\\s+", " ")
                    .trim();

            initialsSpaced = right;                 // "i i i"
            initialsJoined = right.replace(" ", ""); // "iii"
        } else {
            // Caso "I I SOBRENOME"
            String[] t = toks(original); // usa normBasic internamente
            if (t.length > 0) {
                surname = t[t.length - 1];

                StringBuilder esp = new StringBuilder();
                StringBuilder jun = new StringBuilder();
                for (int i = 0; i < t.length - 1; i++) {
                    if (!t[i].isBlank()) {
                        esp.append(t[i].charAt(0)).append(" ");
                        jun.append(t[i].charAt(0));
                    }
                }
                initialsSpaced = esp.toString().trim(); // "i i"
                initialsJoined = jun.toString();        // "ii"
            }
        }

        List<String> out = new ArrayList<>();
        if (!raw.isBlank()) out.add(raw); // como veio (normalizado)

        // mesmas duas variações adicionais
        if (!surname.isBlank() && !initialsSpaced.isBlank()) {
            out.add((surname + " " + initialsSpaced).trim());  // "sobrenome i i"
            out.add((surname + " " + initialsJoined).trim());  // "sobrenome ii"
        }

        // filtra nulos/vazios e remove duplicatas mantendo ordem
        return out.stream()
                .filter(s -> s != null && !s.isBlank())
                .distinct()
                .collect(java.util.stream.Collectors.toList());
    }



    /*  LEVENSHTEIN — E0
        Este metodo apenas compara o nome de citação vs nome do pesquisador.
        Não há pré processamento algum, apenas o algoritmo puro
     */
    private Researcher findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE0(
            String workQuoteName, List<Researcher> remainingResearchers, Work work,
            Researcher curriculumAuthor, double threshold) {

        Researcher none = new Researcher();
        if (remainingResearchers == null) return none;

        for (Researcher r : remainingResearchers) {
            if (r == null) continue;

            String qs = r.getAvailableQuoteNames();
            if (qs != null) {
                for (String ignored : qs.split(";")) total++;
            }

            int dist = Algorithm.levenshtein(r.getName(), workQuoteName);
            if (dist <= threshold) {
                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(r, truth) ? "TP" : "FP";

                matches.add(new String[]{
                        curriculumAuthor.getName(), title, String.valueOf(work.getYear()),
                        workQuoteName, r.getName(), "N/A", String.valueOf(dist), label
                });
                return r;
            }
        }
        return none;
    }

    /*  LEVENSHTEIN — E1
        Converte nome de citação e nome do pesquisador para UTF-8 e minúsculas.
        Remove acentos dos dois
     */
    private Researcher findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE1(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
        Researcher matchedResearcher = new Researcher();

        for (Researcher researcher : remainingResearchers) {
            // Buscando os nomes de citação do pesquisador atual
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
                for (String nomeCitacao : nomesCitacao) {
                    total += 1;
                }
            }
            // Padronizando os nomes de citação para utf8 (caso não seja)
//            String nomeCitacaoConvertido = CharsetManager.convertToUtf8(nomeCitacao.toLowerCase());
            String nomeCitacaoTrabalhoConvertido = CharsetManager.convertToUtf8(workQuoteName.toLowerCase());
            String nomePesquisadorConvertido = CharsetManager.convertToUtf8(researcher.getName().toLowerCase());

            //total += 1;
            int levenshteinOutput = Algorithm.levenshtein(CharsetManager.removerAcentos(nomePesquisadorConvertido), CharsetManager.removerAcentos(nomeCitacaoTrabalhoConvertido));

            // Threshold 2 recommended
            if (levenshteinOutput <= threshold){

                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(researcher, truth) ? "TP" : "FP";

                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(levenshteinOutput),
                        label
                };

                matches.add(row);

                return researcher;
            }
        }
        return matchedResearcher;
    }

    /*  LEVENSHTEIN — E2
        gera variações para os nomes de citação (leftVariants) e nome dos pesquisadores (rightVariants)
        Compara todas variações uma por uma e se o melhor score dessa comparação for maior que o threshold, retorna este pesquisador
     */
    private Researcher findResearchersByQuoteNameWithLevenshteinComparedByResearcherNameE2(
            String workQuoteName,
            List<Researcher> remainingResearchers,
            Work work,
            Researcher curriculumAuthor,
            double threshold // distância absoluta (ex.: 0,1,2)
    ) {
        Researcher matchedResearcher = new Researcher();
        if (remainingResearchers == null || remainingResearchers.isEmpty()) return matchedResearcher;

        // 1) gera variações canônicas da CITAÇÃO
        List<String> leftVariants = citationVariants(workQuoteName);

        for (Researcher researcher : remainingResearchers) {
            if (researcher == null) continue;

            // mantém sua contagem "total"
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
                for (String nomeCitacao : nomesCitacao) total += 1;
            }

            // 2) gera variações canônicas do NOME do pesquisador
            List<String> rightVariants = personVariants(researcher.getName());

            // 3) melhor distância entre todas as combinações
            int bestDist = Integer.MAX_VALUE;
            for (String l : leftVariants) {
                String ln = CharsetManager.removerAcentos(CharsetManager.convertToUtf8(l.toLowerCase()));
                for (String r : rightVariants) {
                    String rn = CharsetManager.removerAcentos(CharsetManager.convertToUtf8(r.toLowerCase()));
                    int d = Algorithm.levenshtein(ln, rn);
                    if (d < bestDist) bestDist = d;
                    if (bestDist == 0) break; // não tem como melhorar
                }
                if (bestDist == 0) break;
            }

            // 4) aceita se a melhor distância <= threshold
            if (bestDist <= threshold) {
                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                Researcher truth = findGroundTruthResearcherSimple(workQuoteName, remainingResearchers);
                String label = sameResearcher(researcher, truth) ? "TP" : "FP";

                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(bestDist),
                        label
                };
                matches.add(row);
                return researcher;
            }
        }
        return matchedResearcher;
    }

    // Old method
    private Researcher findResearchersByQuoteName(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher comparedResearcher) {
        Researcher matchedResearcher = new Researcher();

        for (Researcher researcher : remainingResearchers) {
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
                    logger.info("O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " "+ work.getTitle() + work.getYear() +  "instituto: " + comparedResearcher.getInstitute().getName() + " pesquisador comparado: " + comparedResearcher.getName()+ " ("+ comparedResearcher.getId() +") ");
                    String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                    String[] row = {
                            comparedResearcher.getName(),
                            title,
                            String.valueOf(work.getYear()),
                            workQuoteName,
                            researcher.getName(),
                            "N/A",
                            "N/A",
                    };

                    matches.add(row);
                    return researcher;
                }
            }
        }
        return matchedResearcher;
    }

    public GraphDTO convertResearcherGraphToJson(Graph<Researcher, DefaultWeightedEdge> graph) {
        List<GraphDTO.Vertex> nodes = graph.vertexSet().stream()
                .map(r -> new GraphDTO.Vertex(r.getId(), r.getName()))
                .collect(Collectors.toList());

        List<GraphDTO.Edge> edges = graph.edgeSet().stream()
                .map(e -> new GraphDTO.Edge(graph.getEdgeSource(e).getId(), graph.getEdgeTarget(e).getId(), graph.getEdgeWeight(e)))
                .collect(Collectors.toList());

        return new GraphDTO(nodes, edges);
    }

    public GraphDTO convertInstituteGraphToJson(Graph<Institute, DefaultWeightedEdge> graph) {
        List<GraphDTO.Vertex> nodes = graph.vertexSet().stream()
                .map(r -> new GraphDTO.Vertex(r.getId(), r.getName()))
                .collect(Collectors.toList());

        List<GraphDTO.Edge> edges = graph.edgeSet().stream()
                .map(e -> new GraphDTO.Edge(graph.getEdgeSource(e).getId(), graph.getEdgeTarget(e).getId(), graph.getEdgeWeight(e)))
                .collect(Collectors.toList());

        return new GraphDTO(nodes, edges);
    }

    // Ground-truth: replica a lógica do metodo "verdade" SEM efeitos colaterais
    private Researcher findGroundTruthResearcherSimple(String workQuoteName, List<Researcher> candidates) {
        Researcher empty = new Researcher();
        if (candidates == null) return empty;
        for (Researcher r : candidates) {
            String qs = (r != null) ? r.getAvailableQuoteNames() : null;
            if (qs != null && qs.toLowerCase().contains(workQuoteName.toLowerCase())) {
                return r; // este é o "alvo verdadeiro" segundo sua base
            }
        }
        return empty;
    }

    // Comparação segura por ID (se houver) ou por nome "como está" (sem normalizar)
    private boolean sameResearcher(Researcher a, Researcher b) {
        if (a == null || b == null) return false;
        if (a.getId() != null && b.getId() != null) return a.getId().equals(b.getId());
        String an = a.getName() == null ? "" : a.getName();
        String bn = b.getName() == null ? "" : b.getName();
        return an.equals(bn);
    }
}
