package loganalyzer;

import java.time.LocalDateTime;

class RequestData {
  String requestId;
  LocalDateTime startTime;
  LocalDateTime endTime;
  String errorReason;
  boolean completedNormally = false;
  String confidence;
}
