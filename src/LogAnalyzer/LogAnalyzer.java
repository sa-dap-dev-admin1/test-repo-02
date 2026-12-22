package LogAnalyzer;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LogAnalyzer {

    // --- CONFIGURATION ---
    private static final Pattern BASE_LOG_PATTERN = Pattern.compile(
        "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} GMT)\\s+\\S+\\s+(.*?)\\s+\\S+\\s+-\\s+(.*)$"
    );
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS 'GMT'");

    // --- KEYWORDS ---
    private static final String MSG_START = "messagePattern=Starting AutoFix data generation"; // Fixed typo here
    private static final String MSG_ERROR = "messagePattern=Error in getting Single file autofix generation";
    private static final String MSG_END_WITH_ERROR = "How-To-Fix payload created";
    private static final String MSG_END_SUCCESS = "messagePattern=Autofix process completed successfully";

    public static void main(String[] args) {
        String userHome = System.getProperty("user.home");
        Path logPath = Paths.get(userHome, "Desktop", "integrator-server-siva-2-logs");

        if (args.length > 0) logPath = Paths.get(args[0]);

        System.out.println("==================================================");
        System.out.println("LOG ANALYZER");
        System.out.println("Scanning directory: " + logPath.toAbsolutePath());
        System.out.println("==================================================");

        if (!Files.exists(logPath)) {
            System.err.println("[FATAL] Folder not found at: " + logPath);
            return;
        }

        try {
            analyzeDirectory(logPath);
        } catch (IOException e) {
            e.printStackTrace();
        }
        System.out.println("LOG ANALYZER DONE");
    }

    private static void analyzeDirectory(Path startPath) throws IOException {
        // 1. COLLECT FILES
        List<Path> logFiles = new ArrayList<>();
        Files.walkFileTree(startPath, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (file.toString().contains("integrator-server.log")) {
                    logFiles.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        // 2. SORT FILES (Pivot Logic)
        Pattern datePattern = Pattern.compile("\\.(\\d{2})-(\\d+)");

        Collections.sort(logFiles, new Comparator<Path>() {
            @Override
            public int compare(Path p1, Path p2) {
                String n1 = p1.getFileName().toString();
                String n2 = p2.getFileName().toString();

                if (n1.equals("integrator-server.log")) return 1;
                if (n2.equals("integrator-server.log")) return -1;

                int score1 = getChronologicalScore(n1);
                int score2 = getChronologicalScore(n2);

                if (score1 != score2) return Integer.compare(score1, score2);
                return n1.compareTo(n2);
            }

            private int getChronologicalScore(String filename) {
                Matcher m = datePattern.matcher(filename);
                if (m.find()) {
                    try {
                        int day = Integer.parseInt(m.group(1));
                        int rotation = Integer.parseInt(m.group(2));
                        int monthOffset = (day > 20) ? 0 : 100;
                        return (monthOffset + day) * 100 + rotation;
                    } catch (Exception e) { return 999999; }
                }
                return 999999;
            }
        });

        System.out.println("[INFO] Processing " + logFiles.size() + " files.");

        Map<String, RequestData> allRequests = new HashMap<>();
        Map<String, String> threadToRequestMap = new HashMap<>();
        LinkedList<String> pendingQueue = new LinkedList<>();

        for (Path file : logFiles) {
            System.out.println("   -> Reading: " + file.getFileName());
            processFile(file, allRequests, threadToRequestMap, pendingQueue);
        }

    ReportPrinter.printFinalReport(allRequests);
    }

    private static void processFile(Path file, Map<String, RequestData> allRequests,
                                    Map<String, String> threadToRequestMap, LinkedList<String> pendingQueue) {
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
        LogLineParser.parseLine(line, allRequests, threadToRequestMap, pendingQueue);
            }
        } catch (IOException e) {
            System.err.println("   [ERROR] Failed to read file: " + e.getMessage());
        }
    }

    static class RequestData {
        String requestId;
        LocalDateTime startTime;
        LocalDateTime endTime;
        String errorReason;
        boolean completedNormally = false;
        String confidence;
    }
}
