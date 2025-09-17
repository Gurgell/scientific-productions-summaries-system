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

                        if (stringAlgorithm.equals("jaro-winkler")){
                            connectedResearcher = findResearchersByQuoteNameWithJaroWinklerComparedByResearcherName(
                                    quoteName.getName(),
                                    remainingResearchers.stream().filter(r -> r != null).collect(Collectors.toList()),
                                    work,
                                    researcher,
                                    threshold
                            );
                        } else if (stringAlgorithm.equals("levenshtein")) {
                            connectedResearcher = findResearchersByQuoteNameWithLevenshteinComparedByResearcherName(
                                    quoteName.getName(),
                                    remainingResearchers.stream().filter(r -> r != null).collect(Collectors.toList()),
                                    work,
                                    researcher,
                                    threshold
                            );
                        } else {
                            // Procura na base se existe algum pesquisador que tem o mesmo nome de citação do que esse
                            connectedResearcher = findResearchersByQuoteName(
                                    quoteName.getName(),
                                    remainingResearchers.stream().filter(r -> r != null).collect(Collectors.toList()),
                                    work,
                                    researcher
                            );
                        }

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

//        logger.info("Acertos: " + verdadeiros + "\nFalsos verdadeiros: " + falsosVerdadeiros + "\nVerdadeiros não contabilizados: " + verdadeirosPendentes + "\nTotal: " + total);
//        verdadeiros = 0;
//        falsosVerdadeiros = 0;
//        verdadeirosPendentes = 0;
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

    // Metodo que compara todos os nomes de citação do pesquisador vs nome de citação
//    private Researcher findResearchersByQuoteNameWithJaroWinkler(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
//        Researcher matchedResearcher = new Researcher();
//
//        // Iterando por cada pesquisador que ainda não foi comparado anteriormente
//        for (Researcher researcher : remainingResearchers) {
//
//            // Buscando os nomes de citação do pesquisador atual
//            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
//            if (researcherAvailableQuoteNames != null) {
//                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
//                for (String nomeCitacao : nomesCitacao) {
//                    total += 1;
//
//                    // Padronizando os nomes de citação para utf8 (caso não seja)
//                    String nomeCitacaoConvertido = CharsetManager.convertToUtf8(nomeCitacao.toLowerCase());
//                    String nomeCitacaoTrabalhoConvertido = CharsetManager.convertToUtf8(workQuoteName.toLowerCase());
//
//                    Double jaroWinklerOutput = Algorithm.jaroWinkler(CharsetManager.removerAcentos(nomeCitacaoConvertido), CharsetManager.removerAcentos(nomeCitacaoTrabalhoConvertido));
//
//                    // Threshold 0.97 recommended
//                    if (jaroWinklerOutput > threshold){
//                        String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());
//
//                        String[] row = {
//                                curriculumAuthor.getName(),
//                                title,
//                                String.valueOf(work.getYear()),
//                                workQuoteName, // Oner of Work quote name
//                                researcher.getName(), // Remaining researcher name
//                                nomeCitacao, // Remaining researcher quote name
//                                String.valueOf(jaroWinklerOutput),
//
//                        };
//
////                                workQuoteName, // One of the work quote name
////                                remainingResearchers.stream().filter(r -> r != null).collect(Collectors.toList()), // Remaining researchers
////                                work, // Actual work which have the coautors quote names
////                                researcher,
////                                threshold
//
////                        header.createCell(4).setCellValue("Work Researcher (Author)");
////                        header.createCell(5).setCellValue("Title");
////                        header.createCell(6).setCellValue("Year");
////                        header.createCell(2).setCellValue("Work Researcher Quote Name (Source)");
////                        header.createCell(0).setCellValue("Remaining Researcher (Target) Name");
////                        header.createCell(1).setCellValue("Remaining Researcher (Target) Quote name");
////                        header.createCell(3).setCellValue("Similarity Score");
//
//
//
//                        matches.add(row);
//
//                        //logger.info("Jaro-winkler: O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " " + title + work.getYear() +  "instituto: " + curriculumAuthor.getInstitute().getName() + " pesquisador comparado: " + curriculumAuthor.getName()+ " ("+ curriculumAuthor.getId() +") ");
//                        if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
//                            //logger.info("Acerto");
//                            //verdadeiros += 1;
//                        } else {
//                            //logger.info("Falso verdadeiro");
//                            //falsosVerdadeiros += 1;
//                        }
//
//                        return researcher;
//
//                    }
//                }
//                if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())){
//                    //verdadeirosPendentes += 1;
//                }
//            }
//        }
//        return matchedResearcher;
//    }

    // metodo que compara nome do pesquisador vs nome de citação
    private Researcher findResearchersByQuoteNameWithJaroWinklerComparedByResearcherName(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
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

                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(jaroWinklerScore),
                };

                matches.add(row);

                //logger.info("Jaro-winkler: O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " " + title + work.getYear() +  "instituto: " + comparedResearcher.getInstitute().getName() + " pesquisador comparado: " + comparedResearcher.getName()+ " ("+ comparedResearcher.getId() +") ");
//                        if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
//                            //logger.info("Acerto");
//                            //verdadeiros += 1;
//                        } else {
//                            //logger.info("Falso verdadeiro");
//                            //falsosVerdadeiros += 1;
//                        }

                return researcher;

            }
        }
//                if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())){
//                    //verdadeirosPendentes += 1;
//                }


        return matchedResearcher;
    }

    private Researcher findResearchersByQuoteNameWithLevenshteinComparedByResearcherName(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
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

            //total += 1;
            int levenshteinOutput = Algorithm.levenshtein(CharsetManager.removerAcentos(researcher.getName()), CharsetManager.removerAcentos(nomeCitacaoTrabalhoConvertido));

            // Threshold 2 recommended
            if (levenshteinOutput < threshold){
                //logger.info("Levenshtein: O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " "+ work.getTitle() + work.getYear() +  "instituto: " + comparedResearcher.getInstitute().getName() + " pesquisador comparado: " + comparedResearcher.getName()+ " ("+ comparedResearcher.getId() +") ");
//                        if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
//                            //verdadeiros += 1;
//
//
//                        } else {
//                            //falsosVerdadeiros += 1;
//                        }

                //A ideia é retornar de qualquer jeito.

                String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());

                String[] row = {
                        curriculumAuthor.getName(),
                        title,
                        String.valueOf(work.getYear()),
                        workQuoteName,
                        researcher.getName(),
                        "N/A",
                        String.valueOf(levenshteinOutput),
                };

                matches.add(row);

                return researcher;
            }

//            if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())){
//                //verdadeirosPendentes += 1;
//            }
        }
        return matchedResearcher;
    }

//    private Researcher findResearchersByQuoteNameWithLevenshtein(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher curriculumAuthor, double threshold) {
//        Researcher matchedResearcher = new Researcher();
//
//        for (Researcher researcher : remainingResearchers) {
//            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
//            if (researcherAvailableQuoteNames != null) {
//                List<String> nomesCitacao = new ArrayList<>(Arrays.asList(researcherAvailableQuoteNames.split(";")));
//
//                for (String nomeCitacao : nomesCitacao) {
//                    // Padronizando os nomes de citação para utf8 (caso não seja)
//                    String nomeCitacaoConvertido = CharsetManager.convertToUtf8(nomeCitacao.toLowerCase());
//                    String nomeCitacaoTrabalhoConvertido = CharsetManager.convertToUtf8(workQuoteName.toLowerCase());
//
//                    total += 1;
//                    int levenshteinOutput = Algorithm.levenshtein(CharsetManager.removerAcentos(nomeCitacaoConvertido), CharsetManager.removerAcentos(nomeCitacaoTrabalhoConvertido));
//
//                    // Threshold 2 recommended
//                    if (levenshteinOutput < threshold){
//                        //logger.info("Levenshtein: O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " "+ work.getTitle() + work.getYear() +  "instituto: " + comparedResearcher.getInstitute().getName() + " pesquisador comparado: " + comparedResearcher.getName()+ " ("+ comparedResearcher.getId() +") ");
////                        if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
////                            //verdadeiros += 1;
////
////
////                        } else {
////                            //falsosVerdadeiros += 1;
////                        }
//
//                        //A ideia é retornar de qualquer jeito.
//
//                        String title = (work instanceof Book ? ((Book) work).getChapterTitle() : work.getTitle());
//
//                        String[] row = {
//                                curriculumAuthor.getName(),
//                                title,
//                                String.valueOf(work.getYear()),
//                                workQuoteName,
//                                researcher.getName(),
//                                nomeCitacao,
//                                String.valueOf(levenshteinOutput),
//                        };
//
//                        matches.add(row);
//
//                        return researcher;
//                    }
//                }
//                if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())){
//                    //verdadeirosPendentes += 1;
//                }
//            }
//        }
//        return matchedResearcher;
//    }

    // Old method
    private Researcher findResearchersByQuoteName(String workQuoteName, List<Researcher> remainingResearchers, Work work, Researcher comparedResearcher) {
        Researcher matchedResearcher = new Researcher();

        for (Researcher researcher : remainingResearchers) {
            String researcherAvailableQuoteNames = researcher.getAvailableQuoteNames();
            if (researcherAvailableQuoteNames != null) {
                if (researcherAvailableQuoteNames.toLowerCase().contains(workQuoteName.toLowerCase())) {
                    logger.info("O nome de citação: " + workQuoteName + " instituto: " + researcher.getInstitute().getName() + " retornou o seguinte pesquisador: " + researcher.getName() + " ("+ researcher.getId() +") " + " || work: " + work.getId() + " "+ work.getTitle() + work.getYear() +  "instituto: " + comparedResearcher.getInstitute().getName() + " pesquisador comparado: " + comparedResearcher.getName()+ " ("+ comparedResearcher.getId() +") ");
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
}
