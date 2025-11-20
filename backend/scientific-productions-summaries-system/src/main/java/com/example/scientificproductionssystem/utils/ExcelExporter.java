package com.example.scientificproductionssystem.utils;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

public class ExcelExporter {

    public static void exportMatchesToExcel(List<String[]> matches, String outputPath) throws IOException {
        Workbook workbook = new XSSFWorkbook();
        Sheet sheet = workbook.createSheet("Matches");

        int rowNum = 0;

        // Cabeçalho
        Row header = sheet.createRow(rowNum++);
        header.createCell(0).setCellValue("Work Researcher (Author)");
        header.createCell(1).setCellValue("Title");
        header.createCell(2).setCellValue("Year");
        header.createCell(3).setCellValue("Work Researcher Quote Name (Source)");
        header.createCell(4).setCellValue("Remaining Researcher (Target) Name");
        header.createCell(5).setCellValue("Remaining Researcher (Target) Quote name");
        header.createCell(6).setCellValue("Similarity Score");
        header.createCell(7).setCellValue("Classification");

        for (String[] match : matches) {
            Row row = sheet.createRow(rowNum++);
            for (int i = 0; i < match.length; i++) {
                row.createCell(i).setCellValue(match[i]);
            }
        }

        try (FileOutputStream fileOut = new FileOutputStream(outputPath)) {
            workbook.write(fileOut);
        }
        workbook.close();
    }
}
