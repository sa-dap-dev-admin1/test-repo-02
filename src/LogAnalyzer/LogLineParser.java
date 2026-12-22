package loganalyzer;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedList;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class LogLineParser {

  private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("RequestID: ([\\w-]+)\\.");

  static void parseLine(String line, Map<String, LogAnalyzer.RequestData> allRequests,
                          Map<String, String> threadToRequestMap, LinkedList<String> pendingQueue) {
    Matcher baseMatcher = LogAnalyzer.BASE_LOG_PATTERN.matcher(line);
    if (!baseMatcher.find()) {
      return;
    }

    String timestampStr = baseMatcher.group(1);
    String threadName = baseMatcher.group(2).trim();
    String message = baseMatcher.group(3);

    LocalDateTime timestamp;
    try {
      timestamp = LocalDateTime.parse(timestampStr, LogAnalyzer.DATE_FORMATTER);
    } catch (DateTimeParseException e) {
      return;
    }

    String argsContent = extractArgsContent(message);

    if (message.contains(LogAnalyzer.MSG_START) && argsContent != null) {
      handleStartMessage(argsContent, timestamp, threadName,
          allRequests, threadToRequestMap, pendingQueue);
      return;
    }

    if (message.contains(LogAnalyzer.MSG_ERROR) && argsContent != null) {
      handleErrorMessage(argsContent, timestamp, allRequests, threadToRequestMap, pendingQueue);
      return;
    }

    if (message.contains(LogAnalyzer.MSG_END_WITH_ERROR)) {
      handleEndWithErrorMessage(message, timestamp, allRequests, threadToRequestMap, pendingQueue);
      return;
    }

    if (message.contains(LogAnalyzer.MSG_END_SUCCESS)) {
      handleEndSuccessMessage(threadName, timestamp, allRequests, threadToRequestMap, pendingQueue);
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

  private static void handleStartMessage(
      String argsContent, LocalDateTime timestamp, String threadName,
                                           Map<String, LogAnalyzer.RequestData> allRequests,
                                           Map<String, String> threadToRequestMap,
                                           LinkedList<String> pendingQueue) {
    String requestId = normalizeRequestId(argsContent);
    LogAnalyzer.RequestData data =
        allRequests.getOrDefault(requestId, new LogAnalyzer.RequestData());
    data.requestId = requestId;
    data.startTime = timestamp;
    allRequests.put(requestId, data);
    threadToRequestMap.put(threadName, requestId);
    pendingQueue.add(requestId);
  }

  private static String normalizeRequestId(String argsContent) {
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
    return requestId.trim();
  }

  private static void handleErrorMessage(String argsContent, LocalDateTime timestamp,
                                           Map<String, LogAnalyzer.RequestData> allRequests,
                                           Map<String, String> threadToRequestMap,
                                           LinkedList<String> pendingQueue) {
    if (argsContent.endsWith("]")) {
      argsContent = argsContent.substring(0, argsContent.length() - 1);
    }

    int lastComma = argsContent.lastIndexOf(",");
    if (lastComma == -1) {
      return;
    }

    String requestId = argsContent.substring(lastComma + 1).trim();
    String errorMsg = argsContent.substring(0, lastComma).trim();

    LogAnalyzer.RequestData data =
        allRequests.getOrDefault(requestId, new LogAnalyzer.RequestData());
    data.requestId = requestId;
    data.errorReason = errorMsg;
    data.endTime = timestamp;
    data.confidence = "HIGH";
    allRequests.put(requestId, data);
    pendingQueue.remove(requestId);
    threadToRequestMap.values().remove(requestId);
  }

  private static void handleEndWithErrorMessage(String message, LocalDateTime timestamp,
                                                  Map<String, LogAnalyzer.RequestData> allRequests,
                                                  Map<String, String> threadToRequestMap,
                                                  LinkedList<String> pendingQueue) {
    Matcher m = REQUEST_ID_PATTERN.matcher(message);
    if (!m.find()) {
      return;
    }
    String requestId = m.group(1);
    LogAnalyzer.RequestData data = allRequests.get(requestId);
    if (data == null) {
      return;
    }
    data.endTime = timestamp;
    data.confidence = "HIGH";
    pendingQueue.remove(requestId);
    threadToRequestMap.values().remove(requestId);
  }

  private static void handleEndSuccessMessage(String threadName, LocalDateTime timestamp,
                                                Map<String, LogAnalyzer.RequestData> allRequests,
                                                Map<String, String> threadToRequestMap,
                                                LinkedList<String> pendingQueue) {
    String requestId = threadToRequestMap.get(threadName);
    if (requestId != null) {
      LogAnalyzer.RequestData data = allRequests.get(requestId);
      if (data != null) {
        data.endTime = timestamp;
        data.completedNormally = true;
        data.confidence = "HIGH";
        pendingQueue.remove(requestId);
        threadToRequestMap.remove(threadName);
      }
      return;
    }

    if (pendingQueue.isEmpty()) {
      return;
    }
    String fallbackId = pendingQueue.poll();
    LogAnalyzer.RequestData data = allRequests.get(fallbackId);
    if (data == null) {
      return;
    }
    data.endTime = timestamp;
    data.completedNormally = true;
    data.confidence = "LOW";
    threadToRequestMap.values().remove(fallbackId);
  }
}
