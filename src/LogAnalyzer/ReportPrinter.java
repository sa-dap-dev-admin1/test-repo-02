package loganalyzer;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class ReportPrinter {

  static void printFinalReport(Map<String, RequestData> requestMap) {
    List<RequestData> validRequests = partitionRequests(requestMap);
    Map<String, Integer> summaryCounts = buildSummaryMap(validRequests);
    printSummaryTable(summaryCounts, validRequests.size());

    if (validRequests.isEmpty()) {
      System.out.println("\nNo completed requests found.");
      return;
    }

    printDetailedTable(validRequests);
  }

  private static List<RequestData> partitionRequests(Map<String, RequestData> requestMap) {
    List<RequestData> valid = new ArrayList<>();
    for (RequestData req : requestMap.values()) {
      boolean isFailed = (req.errorReason != null);
      boolean isSuccess = req.completedNormally;
      if (isFailed || isSuccess) {
        valid.add(req); }
    }
    return valid;
  }

  private static Map<String, Integer> buildSummaryMap(List<RequestData> validRequests) {
    Map<String, Integer> summaryCounts = new HashMap<>();
    for (RequestData req : validRequests) {
      String cleanError = cleanErrorLabel(req.errorReason);
      summaryCounts.put(cleanError, summaryCounts.getOrDefault(cleanError, 0) + 1);
    }
    return summaryCounts;
  }

  private static String cleanErrorLabel(String errorReason) {
    if (errorReason == null) {
      return "-"; }
    if (errorReason.startsWith("[") && errorReason.endsWith("]")) {
      return errorReason.substring(1, errorReason.length() - 1);
    }
    return errorReason;
  }

  private static void printSummaryTable(Map<String, Integer> summaryCounts, int totalValid) {
    System.out.println("\n");
    System.out.println(
        "=========================================================================================================");
    System.out.println("FINAL ANALYSIS REPORT");
    System.out.println("Total Completed Requests: " + totalValid);
    System.out.println(
        "=========================================================================================================");

    System.out.println("\n--- SUMMARY BY ERROR REASON ---");
    System.out.printf("%-80s | %s%n", "Error Reason", "Count");
    System.out.println(
        "---------------------------------------------------------------------------------------------------------");

    List<Map.Entry<String, Integer>> sortedSummary = new ArrayList<>(summaryCounts.entrySet());
    sortedSummary.sort((e1, e2) -> e2.getValue().compareTo(e1.getValue()));

    for (Map.Entry<String, Integer> entry : sortedSummary) {
      String cleanKey = entry.getKey();
      if (cleanKey.length() > 77) {
        cleanKey = cleanKey.substring(0, 74) + "..."; }
      System.out.printf("%-80s | %d%n", cleanKey, entry.getValue());
    }
    System.out.println(
        "---------------------------------------------------------------------------------------------------------");
  }

  private static void printDetailedTable(List<RequestData> validRequests) {
    validRequests.sort((r1, r2) -> {
      String e1 = (r1.errorReason == null) ? "ZZZZ_SUCCESS" : r1.errorReason;
      String e2 = (r2.errorReason == null) ? "ZZZZ_SUCCESS" : r2.errorReason;
      int errorCompare = e1.compareTo(e2);
      if (errorCompare != 0) {
        return errorCompare; }
      if (r1.startTime == null && r2.startTime == null) {
        return 0; }
      if (r1.startTime == null) {
        return 1; }
      if (r2.startTime == null) {
        return -1; }
      return r1.startTime.compareTo(r2.startTime);
    });

    System.out.println("\n--- DETAILED REQUESTS ---");
    System.out.printf("%-36s | %-12s | %-12s | %-10s | %s%n",
            "Request ID", "Duration(s)", "Status", "Confidence", "Error Reason");
    System.out.println(
        "---------------------------------------------------------------------------------------------------------");

    for (RequestData req : validRequests) {
      printDetailRow(req);
    }
    System.out.println(
        "---------------------------------------------------------------------------------------------------------");
  }

  private static void printDetailRow(RequestData req) {
    String status = resolveStatus(req);
    double durationSeconds = resolveDuration(req);
    String conf = (req.confidence != null) ? req.confidence : "-";
    String cleanError = cleanErrorLabel(req.errorReason);
    if (cleanError.length() > 50) {
      cleanError = cleanError.substring(0, 47) + "..."; }

    System.out.printf("%-36s | %-12.2f | %-12s | %-10s | %s%n",
            req.requestId, durationSeconds, status, conf, cleanError);
  }

  private static String resolveStatus(RequestData req) {
    if (req.errorReason != null) {
      return "FAILED"; }
    if (req.completedNormally) {
      return "SUCCESS"; }
    return "UNKNOWN";
  }

  private static double resolveDuration(RequestData req) {
    if (req.startTime == null || req.endTime == null) {
      return 0.0; }
    long durationMillis = ChronoUnit.MILLIS.between(req.startTime, req.endTime);
    return durationMillis / 1000.0;
  }
}
