package loganalyzer;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class ReportPrinter {

  static void printFinalReport(Map<String, LogAnalyzer.RequestData> requestMap) {
    List<LogAnalyzer.RequestData> validRequests = new ArrayList<>();
    filterValidRequests(requestMap, validRequests);

    Map<String, Integer> summaryCounts = buildSummaryCount(validRequests);
    printHeader(validRequests.size());
    printSummaryTable(summaryCounts);

    if (validRequests.isEmpty()) {
      System.out.println("\nNo completed requests found.");
      return;
    }

    sortDetailedRows(validRequests);
    printDetailedRows(validRequests);
  }

  private static void filterValidRequests(Map<String, LogAnalyzer.RequestData> requestMap,
                                            List<LogAnalyzer.RequestData> validRequests) {
    for (LogAnalyzer.RequestData req : requestMap.values()) {
      boolean isFailed = (req.errorReason != null);
      boolean isSuccess = req.completedNormally;
      if (isFailed || isSuccess) {
        validRequests.add(req);
      }
    }
  }

  private static Map<String, Integer> buildSummaryCount(
      List<LogAnalyzer.RequestData> validRequests) {
    Map<String, Integer> summaryCounts = new HashMap<>();
    for (LogAnalyzer.RequestData req : validRequests) {
      String cleanError = stripBrackets((req.errorReason == null) ? "-" : req.errorReason);
      summaryCounts.put(cleanError, summaryCounts.getOrDefault(cleanError, 0) + 1);
    }
    return summaryCounts;
  }

  private static String stripBrackets(String value) {
    if (value.startsWith("[") && value.endsWith("]")) {
      return value.substring(1, value.length() - 1);
    }
    return value;
  }

  private static void printHeader(int totalCount) {
    System.out.println("\n");
    System.out.println(
        "==========================================================="
        + "============================================================");
    System.out.println("FINAL ANALYSIS REPORT");
    System.out.println("Total Completed Requests: " + totalCount);
    System.out.println(
        "==========================================================="
        + "============================================================");
  }

  private static void printSummaryTable(Map<String, Integer> summaryCounts) {
    System.out.println("\n--- SUMMARY BY ERROR REASON ---");
    System.out.printf("%-80s | %s%n", "Error Reason", "Count");
    System.out.println(
        "-----------------------------------------------------------"
        + "------------------------------------------------------------");

    List<Map.Entry<String, Integer>> sortedSummary = new ArrayList<>(summaryCounts.entrySet());
    sortedSummary.sort((e1, e2) -> e2.getValue().compareTo(e1.getValue()));

    for (Map.Entry<String, Integer> entry : sortedSummary) {
      String cleanKey = entry.getKey();
      if (cleanKey.length() > 77) {
        cleanKey = cleanKey.substring(0, 74) + "...";
      }
      System.out.printf("%-80s | %d%n", cleanKey, entry.getValue());
    }
    System.out.println(
        "-----------------------------------------------------------"
        + "------------------------------------------------------------");
  }

  private static void sortDetailedRows(List<LogAnalyzer.RequestData> validRequests) {
    validRequests.sort((r1, r2) -> {
      String e1 = (r1.errorReason == null) ? "ZZZZ_SUCCESS" : r1.errorReason;
      String e2 = (r2.errorReason == null) ? "ZZZZ_SUCCESS" : r2.errorReason;
      int errorCompare = e1.compareTo(e2);
      if (errorCompare != 0) {
        return errorCompare;
      }

            // --- FIX FOR IllegalArgumentException ---
          // Must strictly handle all null permutations to preserve the comparison contract
      if (r1.startTime == null && r2.startTime == null) {
        return 0;
      }
      if (r1.startTime == null) {
        return 1;
      }
      if (r2.startTime == null) {
        return -1;
      }
          // ----------------------------------------

      return r1.startTime.compareTo(r2.startTime);
    });
  }

  private static void printDetailedRows(List<LogAnalyzer.RequestData> validRequests) {
    System.out.println("\n--- DETAILED REQUESTS ---");
    System.out.printf("%-36s | %-12s | %-12s | %-10s | %s%n",
        "Request ID", "Duration(s)", "Status", "Confidence", "Error Reason");
    System.out.println(
        "-----------------------------------------------------------"
        + "------------------------------------------------------------");

    for (LogAnalyzer.RequestData req : validRequests) {
      String status = deriveStatus(req);
      double durationSeconds = computeDuration(req);
      String conf = (req.confidence != null) ? req.confidence : "-";
      String cleanError = formatError(req.errorReason);

      System.out.printf("%-36s | %-12.2f | %-12s | %-10s | %s%n",
                req.requestId, durationSeconds, status, conf, cleanError);
    }
    System.out.println(
        "-----------------------------------------------------------"
        + "------------------------------------------------------------");
  }

  private static String deriveStatus(LogAnalyzer.RequestData req) {
    if (req.errorReason != null) {
      return "FAILED";
    }
    if (req.completedNormally) {
      return "SUCCESS";
    }
    return "UNKNOWN";
  }

  private static double computeDuration(LogAnalyzer.RequestData req) {
    if (req.startTime == null || req.endTime == null) {
      return 0.0;
    }
    long durationMillis = ChronoUnit.MILLIS.between(req.startTime, req.endTime);
    return durationMillis / 1000.0;
  }

  private static String formatError(String errorReason) {
    String cleanError = (errorReason == null) ? "-" : errorReason;
    cleanError = stripBrackets(cleanError);
    if (cleanError.length() > 50) {
      cleanError = cleanError.substring(0, 47) + "...";
    }
    return cleanError;
  }
}
