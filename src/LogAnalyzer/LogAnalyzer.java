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
    }

    private static void analyzeDirectory(Path startPath) throws IOException {
    List<Path> logFiles = collectLogFiles(startPath);

    Collections.sort(logFiles, buildLogFileComparator());

    System.out.println("[INFO] Processing " + logFiles.size() + " files.");

    Map<String, RequestData> allRequests = new HashMap<>();
    Map<String, String> threadToRequestMap = new HashMap<>();
    LinkedList<String> pendingQueue = new LinkedList<>();

    for (Path file : logFiles) {
      System.out.println("   -> Reading: " + file.getFileName());
      processFile(file, allRequests, threadToRequestMap, pendingQueue);
    }

    printFinalReport(allRequests);
  }

  private static List<Path> collectLogFiles(Path startPath) throws IOException {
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
    return logFiles;
  }

  private static Comparator<Path> buildLogFileComparator() {
    return new Comparator<Path>() {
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
        };
  }

  private static int getChronologicalScore(String filename) {
    Pattern datePattern = Pattern.compile("\\.(\\d{2})-(\\d+)");
    Matcher m = datePattern.matcher(filename);
    if (m.find()) {
      try {
        int day = Integer.parseInt(m.group(1));
        int rotation = Integer.parseInt(m.group(2));
        int monthOffset = (day > 20) ? 0 : 100;
        return (monthOffset + day) * 100 + rotation;
      } catch (Exception e) {
        return 999999;
      }
    }
    return 999999;
    }

    private static void processFile(Path file, Map<String, RequestData> allRequests,
                                    Map<String, String> threadToRequestMap, LinkedList<String> pendingQueue) {
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
                parseLine(line, allRequests, threadToRequestMap, pendingQueue);
            }
        } catch (IOException e) {
            System.err.println("   [ERROR] Failed to read file: " + e.getMessage());
        }
    }

    private static void parseLine(String line, Map<String, RequestData> allRequests,
                                  Map<String, String> threadToRequestMap, LinkedList<String> pendingQueue) {
        Matcher baseMatcher = BASE_LOG_PATTERN.matcher(line);
        if (!baseMatcher.find()) return;

        String timestampStr = baseMatcher.group(1);
        String threadName = baseMatcher.group(2).trim();
        String message = baseMatcher.group(3);

        LocalDateTime timestamp;
        try {
            timestamp = LocalDateTime.parse(timestampStr, DATE_FORMATTER);
        } catch (DateTimeParseException e) {
            return;
        }

    String argsContent = extractArgsContent(message);

    if (message.contains(MSG_START)) {
      handleStart(message, argsContent, threadName, timestamp, allRequests,
          threadToRequestMap, pendingQueue);
      return;
    }

    if (message.contains(MSG_ERROR)) {
      handleError(argsContent, timestamp, allRequests, threadToRequestMap, pendingQueue);
      return;
    }

    if (message.contains(MSG_END_WITH_ERROR)) {
      handleEndWithError(message, timestamp, allRequests, pendingQueue, threadToRequestMap);
      return;
    }

    if (message.contains(MSG_END_SUCCESS)) {
      handleEndSuccess(threadName, timestamp, allRequests, threadToRequestMap, pendingQueue);
    }
  }

  private static String extractArgsContent(String message) {
        int startIdx = message.indexOf("stringArgs=[");
    if (startIdx == -1) {
      return null;
    }
    startIdx += "stringArgs=[".length();
    int endIdx = message.lastIndexOf(", throwable=");
    if (endIdx == -1) {
      endIdx = message.lastIndexOf("]");
    }
    if (endIdx > startIdx) {
      return message.substring(startIdx, endIdx);
    }
    return null;
  }

  private static void handleStart(String message, String argsContent, String threadName,
                                    LocalDateTime timestamp, Map<String, RequestData> allRequests,
                                  Map<String, String> threadToRequestMap,
                                  LinkedList<String> pendingQueue) {
    if (argsContent == null) {
      return;
    }

    String requestId = argsContent.trim();
    if (requestId.endsWith("]")) {
      requestId = requestId.substring(0, requestId.length() - 1);
    }
    if (requestId.startsWith("[")) {
      requestId = requestId.substring(1);
    }
    if (requestId.contains(",")) {
      requestId = requestId.split(",")[0].trim();
    }
    requestId = requestId.trim();

    RequestData data = allRequests.getOrDefault(requestId, new RequestData());
    data.requestId = requestId;
    data.startTime = timestamp;

    allRequests.put(requestId, data);
    threadToRequestMap.put(threadName, requestId);
    pendingQueue.add(requestId);
  }

  private static void handleError(String argsContent, LocalDateTime timestamp,
                                    Map<String, RequestData> allRequests,
                                  Map<String, String> threadToRequestMap,
                                  LinkedList<String> pendingQueue) {
    if (argsContent == null) {
      return;
    }

    String args = argsContent;
    if (args.endsWith("]")) {
      args = args.substring(0, args.length() - 1);
    }

    String requestId = null;
    String errorMsg = null;

    int lastComma = args.lastIndexOf(",");
    if (lastComma != -1) {
      requestId = args.substring(lastComma + 1).trim();
      errorMsg = args.substring(0, lastComma).trim();
    }

    if (requestId == null) {
      return;
    }

    RequestData data = allRequests.getOrDefault(requestId, new RequestData());
    data.requestId = requestId;
    data.errorReason = errorMsg;
    data.endTime = timestamp;
    data.confidence = "HIGH";

    allRequests.put(requestId, data);
    pendingQueue.remove(requestId);
    threadToRequestMap.values().remove(requestId);
  }

  private static void handleEndWithError(String message, LocalDateTime timestamp,
                                           Map<String, RequestData> allRequests,
                                           LinkedList<String> pendingQueue,
                                           Map<String, String> threadToRequestMap) {
    Matcher m = Pattern.compile("RequestID: ([\\w-]+)\\.").matcher(message);
    if (!m.find()) {
      return;
    }

    String requestId = m.group(1);
    RequestData data = allRequests.get(requestId);
    if (data != null) {
      data.endTime = timestamp;
      data.confidence = "HIGH";
      pendingQueue.remove(requestId);
      threadToRequestMap.values().remove(requestId);
    }
  }

  private static void handleEndSuccess(String threadName, LocalDateTime timestamp,
                                         Map<String, RequestData> allRequests,
                                         Map<String, String> threadToRequestMap,
                                         LinkedList<String> pendingQueue) {
    String requestId = threadToRequestMap.get(threadName);

    if (requestId != null) {
      RequestData data = allRequests.get(requestId);
      if (data != null) {
        data.endTime = timestamp;
        data.completedNormally = true;
        data.confidence = "HIGH";
        pendingQueue.remove(requestId);
        threadToRequestMap.remove(threadName);
      }
      return;
    }

    if (!pendingQueue.isEmpty()) {
      String fallbackId = pendingQueue.poll();
      RequestData data = allRequests.get(fallbackId);
      if (data != null) {
        data.endTime = timestamp;
        data.completedNormally = true;
        data.confidence = "LOW";
        threadToRequestMap.values().remove(fallbackId);
            }
        }
    }

    private static void printFinalReport(Map<String, RequestData> requestMap) {
    ReportPrinter.print(requestMap);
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
