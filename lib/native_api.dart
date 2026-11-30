import 'dart:convert';

import 'package:flutter/services.dart';

import 'format.dart';

/// Snapshot of permissions, settings and Spam folder counts.
class AppStatus {
  const AppStatus({
    required this.smsPermission,
    required this.notificationAccess,
    this.contactsPermission = false,
    required this.isDefaultSmsApp,
    required this.defaultSmsApp,
    required this.previousDefaultSmsApp,
    required this.liveFilter,
    required this.dailyCleanup,
    required this.totalSpam,
    required this.pendingDelete,
    required this.silencedToday,
    this.restorable = 0,
    this.version = '',
    required this.retentionDays,
  });

  final bool smsPermission;
  final bool notificationAccess;
  final bool contactsPermission;
  final bool isDefaultSmsApp;
  final String? defaultSmsApp;
  final String? previousDefaultSmsApp;
  final bool liveFilter;
  final bool dailyCleanup;
  final int totalSpam;
  final int pendingDelete;
  final int silencedToday;

  /// Deleted texts that no longer count as spam and can be put back.
  final int restorable;

  /// "0.16.0 (build 42)".
  final String version;
  final int retentionDays;

  /// The user's normal messaging app, for "switch back to ..." prompts.
  String get messagingAppName =>
      (isDefaultSmsApp ? previousDefaultSmsApp : defaultSmsApp) ??
      'your messaging app';

  factory AppStatus.fromMap(Map<Object?, Object?> m) {
    final counts = (m['counts'] as Map?) ?? const {};
    return AppStatus(
      smsPermission: m['smsPermission'] == true,
      notificationAccess: m['notificationAccess'] == true,
      contactsPermission: m['contactsPermission'] == true,
      isDefaultSmsApp: m['isDefaultSmsApp'] == true,
      defaultSmsApp: m['defaultSmsApp'] as String?,
      previousDefaultSmsApp: m['previousDefaultSmsApp'] as String?,
      liveFilter: m['liveFilter'] == true,
      dailyCleanup: m['dailyCleanup'] == true,
      totalSpam: (counts['total'] as num?)?.toInt() ?? 0,
      pendingDelete: (counts['pending'] as num?)?.toInt() ?? 0,
      silencedToday: (counts['silencedToday'] as num?)?.toInt() ?? 0,
      restorable: (counts['restorable'] as num?)?.toInt() ?? 0,
      version: m['version'] as String? ?? '',
      retentionDays: (m['retentionDays'] as num?)?.toInt() ?? 90,
    );
  }
}

enum SpamStatus { silenced, pendingDelete, deleted }

/// Kind of spam; keys match the native Classifier.Category keys.
enum SpamCategory {
  political('political', 'Political'),
  commercial('commercial', 'Commercial'),
  phishing('phishing', 'Phishing / scam'),

  /// Not spam: old texts deleted by "Prune old messages".
  pruned('pruned', 'Old messages');

  /// The kinds of spam the filter can be switched on/off for.
  static const filterable = [political, commercial, phishing];

  const SpamCategory(this.key, this.label);

  final String key;
  final String label;

  static SpamCategory? fromKey(Object? key) =>
      values.where((c) => c.key == key).firstOrNull;
}

/// Spam filed in one calendar month, by category (pruned texts excluded).
class MonthStats {
  MonthStats(this.year, this.month, [Map<SpamCategory, int>? counts])
    : counts = counts ?? {};

  final int year;

  /// 1-12.
  final int month;
  final Map<SpamCategory, int> counts;

  int count(SpamCategory c) => counts[c] ?? 0;
  int get total => counts.values.fold(0, (a, b) => a + b);

  /// Folds native rows ({month: "YYYY-MM", category, count}) into one entry
  /// per month, oldest first, with empty months filled in.
  static List<MonthStats> fromRows(List<Map<Object?, Object?>> rows) {
    final byKey = <int, MonthStats>{};
    for (final r in rows) {
      final category = SpamCategory.fromKey(r['category']);
      final parts = (r['month'] as String? ?? '').split('-');
      if (category == null ||
          category == SpamCategory.pruned ||
          parts.length != 2) {
        continue;
      }
      final y = int.tryParse(parts[0]);
      final m = int.tryParse(parts[1]);
      if (y == null || m == null || m < 1 || m > 12) continue;
      final s = byKey.putIfAbsent(y * 12 + m - 1, () => MonthStats(y, m));
      s.counts[category] =
          s.count(category) + ((r['count'] as num?)?.toInt() ?? 0);
    }
    if (byKey.isEmpty) return [];
    final first = byKey.keys.reduce((a, b) => a < b ? a : b);
    final last = byKey.keys.reduce((a, b) => a > b ? a : b);
    return [
      for (var k = first; k <= last; k++)
        byKey[k] ?? MonthStats(k ~/ 12, k % 12 + 1),
    ];
  }
}

/// How sure the filter is that a text is spam, from its score (filtered at 3).
enum Confidence {
  unsure('Unsure', 'might not be spam'),
  likely('Likely', 'likely spam'),
  certain('Certain', 'almost certainly spam');

  const Confidence(this.label, this.description);

  final String label;

  /// For sentences: "score 3.5 · might not be spam".
  final String description;

  static const unsureBelow = 4.0;
  static const certainFrom = 6.0;

  static Confidence ofScore(double score) =>
      score < unsureBelow ? unsure : (score < certainFrom ? likely : certain);
}

/// One message in the Spam folder.
class SpamEntry {
  const SpamEntry({
    required this.id,
    required this.source,
    required this.status,
    required this.sender,
    required this.body,
    required this.messageTime,
    required this.filedAt,
    required this.score,
    required this.reasons,
    this.category = SpamCategory.political,
    this.stopKeyword,
    this.stopSentAt,
  });

  final int id;
  final String source;
  final SpamStatus status;
  final String sender;
  final String body;
  final DateTime messageTime;
  final DateTime filedAt;
  final double score;
  final List<String> reasons;
  final SpamCategory category;

  /// The opt-out reply its footer asks for ("STOP", "END"), or null if the
  /// text has no opt-out footer or the sender can't be texted back.
  final String? stopKeyword;

  /// When you sent this sender STOP, if you have.
  final DateTime? stopSentAt;

  String get statusLabel => switch (status) {
    SpamStatus.silenced =>
      'Notification silenced. If it stays like this after a scan, it came '
          'as an RCS chat message, which Android doesn\'t let other apps delete.',
    SpamStatus.pendingDelete => 'Waiting to be deleted from inbox',
    SpamStatus.deleted => 'Deleted from inbox',
  };

  /// Null for texts that aren't spam verdicts ("Old messages" from Prune).
  Confidence? get confidence =>
      category == SpamCategory.pruned ? null : Confidence.ofScore(score);

  /// Least sure first (most likely mistakes on top), then newest first;
  /// pruned texts last.
  static int leastSureFirst(SpamEntry a, SpamEntry b) {
    final ca = a.confidence?.index ?? Confidence.values.length;
    final cb = b.confidence?.index ?? Confidence.values.length;
    if (ca != cb) return ca.compareTo(cb);
    return b.messageTime.compareTo(a.messageTime);
  }

  factory SpamEntry.fromMap(Map<Object?, Object?> m) => SpamEntry(
    id: (m['id'] as num).toInt(),
    source: m['source'] as String? ?? '',
    status: switch (m['status']) {
      'pending_delete' => SpamStatus.pendingDelete,
      'deleted' => SpamStatus.deleted,
      _ => SpamStatus.silenced,
    },
    sender: m['sender'] as String? ?? '',
    body: m['body'] as String? ?? '',
    messageTime: DateTime.fromMillisecondsSinceEpoch(
      (m['messageTime'] as num).toInt(),
    ),
    filedAt: DateTime.fromMillisecondsSinceEpoch((m['filedAt'] as num).toInt()),
    score: (m['score'] as num?)?.toDouble() ?? 0,
    reasons: ((m['reasons'] as List?) ?? const []).cast<String>(),
    category: SpamCategory.fromKey(m['category']) ?? SpamCategory.political,
    stopKeyword: m['stopKeyword'] as String?,
    stopSentAt: m['stopSentAt'] == null
        ? null
        : DateTime.fromMillisecondsSinceEpoch((m['stopSentAt'] as num).toInt()),
  );
}

class FilterSettings {
  const FilterSettings({
    required this.liveFilter,
    required this.dailyCleanup,
    required this.customKeywords,
    required this.allowedSenders,
    this.categories = const {...SpamCategory.filterable},
    this.ownerNames = const [],
    this.suggestedName,
    this.sendStopReplies = false,
  });

  final bool liveFilter;
  final bool dailyCleanup;
  final List<String> customKeywords;
  final List<String> allowedSenders;

  /// Which kinds of spam are filtered.
  final Set<SpamCategory> categories;

  /// Your first name and nicknames; texts greeting anyone else are scams.
  final List<String> ownerNames;

  /// First name from the phone's owner profile, offered when [ownerNames] is empty.
  final String? suggestedName;

  /// Reply STOP/END to mass texters when deleting their texts.
  final bool sendStopReplies;

  factory FilterSettings.fromMap(Map<Object?, Object?> m) => FilterSettings(
    liveFilter: m['liveFilter'] == true,
    dailyCleanup: m['dailyCleanup'] == true,
    customKeywords: ((m['customKeywords'] as List?) ?? const []).cast<String>(),
    allowedSenders: ((m['allowedSenders'] as List?) ?? const []).cast<String>(),
    categories: m['categories'] == null
        ? {...SpamCategory.filterable}
        : {for (final k in m['categories'] as List) ?SpamCategory.fromKey(k)},
    ownerNames: ((m['ownerNames'] as List?) ?? const []).cast<String>(),
    suggestedName: m['suggestedName'] as String?,
    sendStopReplies: m['sendStopReplies'] == true,
  );
}

/// One sender's old texts that "Prune old messages" would delete.
class PruneGroup {
  const PruneGroup({
    required this.sender,
    required this.count,
    required this.oldest,
    required this.newest,
    required this.sample,
  });

  final String sender;
  final int count;
  final DateTime oldest;
  final DateTime newest;
  final String sample;

  factory PruneGroup.fromMap(Map<Object?, Object?> m) => PruneGroup(
    sender: m['sender'] as String? ?? '',
    count: (m['count'] as num?)?.toInt() ?? 0,
    oldest: DateTime.fromMillisecondsSinceEpoch((m['oldest'] as num).toInt()),
    newest: DateTime.fromMillisecondsSinceEpoch((m['newest'] as num).toInt()),
    sample: m['sample'] as String? ?? '',
  );
}

/// A sender flagged for sending political texts (everything from it is filtered).
class FlaggedSender {
  const FlaggedSender({
    required this.sender,
    required this.flaggedAt,
    required this.messages,
  });

  /// Normalized: last 10 digits of a phone number, or a lower-cased name.
  final String sender;
  final DateTime flaggedAt;

  /// How many of its texts are in the Spam folder.
  final int messages;

  /// "(504) 294-4686" for 10-digit numbers; otherwise as stored.
  String get display {
    final s = sender;
    if (RegExp(r'^\d{10}$').hasMatch(s)) {
      return '(${s.substring(0, 3)}) ${s.substring(3, 6)}-${s.substring(6)}';
    }
    return s;
  }

  factory FlaggedSender.fromMap(Map<Object?, Object?> m) => FlaggedSender(
    sender: m['sender'] as String? ?? '',
    flaggedAt: DateTime.fromMillisecondsSinceEpoch(
      (m['addedAt'] as num?)?.toInt() ?? 0,
    ),
    messages: (m['messages'] as num?)?.toInt() ?? 0,
  );
}

class ClassifyResult {
  const ClassifyResult({
    required this.score,
    required this.spam,
    required this.reasons,
    this.category,
  });

  final double score;
  final bool spam;
  final List<String> reasons;

  /// The winning category when [spam]; null otherwise.
  final SpamCategory? category;
}

class ScanResult {
  const ScanResult({
    required this.scanned,
    required this.newlyFiled,
    required this.pending,
    this.texts = 0,
    this.pictureMessages = 0,
    this.full = true,
  });

  final int scanned;
  final int newlyFiled;
  final int texts;
  final int pictureMessages;

  /// Every message was checked (vs. only ones since the last scan).
  final bool full;

  /// "Checked 27,412 texts + 2,624 picture messages" (+ "since the last scan").
  String get summary {
    final what = pictureMessages > 0
        ? '${plural(texts, 'text')} + ${plural(pictureMessages, 'picture message')}'
        : plural(texts, 'text');
    return 'Checked $what${full ? '' : ' since the last scan'}';
  }

  final int pending;
}

/// An opt-out reply to send while deleting.
class StopReply {
  const StopReply(
    this.address,
    this.keyword, {
    this.originalBody,
    this.originalTime,
  });

  final String address;
  final String keyword;

  /// The text that prompted the reply, kept as evidence.
  final String? originalBody;
  final DateTime? originalTime;

  Map<String, Object?> toMap() => {
    'address': address,
    'keyword': keyword,
    'originalBody': originalBody,
    'originalTime': originalTime?.millisecondsSinceEpoch,
  };
}

/// A sender you sent STOP to, and whether it kept texting.
class StopRequest {
  const StopRequest({
    required this.sender,
    required this.address,
    required this.keyword,
    required this.sentAt,
    required this.status,
    required this.violations,
    this.lastViolation,
    this.earlyTexts = 0,
    this.statusAt,
    this.originalBody,
    this.originalTime,
    DateTime? graceEndsAt,
  }) : graceEndsAt = graceEndsAt ?? sentAt;

  /// Normalized, for [NativeApi.listViolations].
  final String sender;
  final String address;
  final String keyword;
  final DateTime sentAt;

  /// "queued", "sent" or "failed".
  final String status;

  /// When the phone network confirmed the send (or the failure).
  final DateTime? statusAt;

  /// The text from them that prompted your reply (null for replies sent
  /// before this was recorded).
  final String? originalBody;
  final DateTime? originalTime;

  /// Senders get 10 business days to honor a STOP (FCC rule); texts after
  /// this are violations.
  final DateTime graceEndsAt;

  /// Texts it sent after [graceEndsAt] (not counting an unsubscribe
  /// confirmation).
  final int violations;

  /// Texts within the grace period: allowed, but recorded.
  final int earlyTexts;
  final DateTime? lastViolation;

  bool get failed => status == 'failed';

  factory StopRequest.fromMap(Map<Object?, Object?> m) {
    DateTime? time(String key) => m[key] == null
        ? null
        : DateTime.fromMillisecondsSinceEpoch((m[key] as num).toInt());
    return StopRequest(
      sender: m['sender'] as String? ?? '',
      address: m['address'] as String? ?? '',
      keyword: m['keyword'] as String? ?? 'STOP',
      sentAt: time('sentAt')!,
      status: m['status'] as String? ?? 'queued',
      statusAt: time('statusAt'),
      originalBody: m['originalBody'] as String?,
      originalTime: time('originalTime'),
      graceEndsAt: time('graceEndsAt'),
      violations: (m['violations'] as num?)?.toInt() ?? 0,
      earlyTexts: (m['earlyTexts'] as num?)?.toInt() ?? 0,
      lastViolation: time('lastViolation'),
    );
  }
}

/// A text a sender sent after you replied STOP.
class StopViolation {
  const StopViolation(this.time, this.body);

  final DateTime time;
  final String body;
}

/// STOP replies sent, and senders who texted anyway, in one month.
class MonthStops {
  const MonthStops(this.year, this.month, this.stops, this.violators);

  final int year;

  /// 1-12.
  final int month;
  final int stops;
  final int violators;
}

class DeleteResult {
  const DeleteResult({required this.deleted, required this.failed});

  final int deleted;
  final int failed;
}

class ExportResult {
  const ExportResult({required this.count, required this.files});

  final int count;
  final List<String> files;
}

/// One text the last scan looked at, with its scores (the debug page).
class ScanRow {
  const ScanRow({
    required this.sender,
    required this.time,
    required this.body,
    required this.spam,
    required this.category,
    required this.score,
    required this.scores,
    required this.reasons,
  });

  final String sender;
  final DateTime time;
  final String body;
  final bool spam;
  final SpamCategory? category;
  final double score;
  final Map<SpamCategory, double> scores;
  final Map<SpamCategory, List<String>> reasons;

  Confidence? get confidence => spam ? Confidence.ofScore(score) : null;

  factory ScanRow.fromJson(Map<String, Object?> j) => ScanRow(
    sender: j['sender'] as String? ?? '',
    time: DateTime.fromMillisecondsSinceEpoch(
      (j['time'] as num?)?.toInt() ?? 0,
    ),
    body: j['body'] as String? ?? '',
    spam: j['spam'] == true,
    category: SpamCategory.fromKey(j['category']),
    score: (j['score'] as num?)?.toDouble() ?? 0,
    scores: {
      for (final e in ((j['scores'] as Map?) ?? const {}).entries)
        ?SpamCategory.fromKey(e.key): (e.value as num).toDouble(),
    },
    reasons: {
      for (final e in ((j['reasons'] as Map?) ?? const {}).entries)
        ?SpamCategory.fromKey(e.key): (e.value as List).cast<String>(),
    },
  );
}

/// The last scan's newest texts and verdicts.
class ScanDebug {
  const ScanDebug({
    required this.scanAt,
    required this.full,
    required this.scanned,
    required this.rows,
  });

  final DateTime scanAt;
  final bool full;
  final int scanned;
  final List<ScanRow> rows;

  static ScanDebug? fromJsonString(String? json) {
    if (json == null || json.isEmpty) return null;
    final j = jsonDecode(json) as Map<String, Object?>;
    return ScanDebug(
      scanAt: DateTime.fromMillisecondsSinceEpoch(
        (j['scanAt'] as num?)?.toInt() ?? 0,
      ),
      full: j['full'] == true,
      scanned: (j['scanned'] as num?)?.toInt() ?? 0,
      rows: [
        for (final r in (j['rows'] as List? ?? const []))
          ScanRow.fromJson((r as Map).cast<String, Object?>()),
      ],
    );
  }
}

/// Everything the UI needs from the Android side. Abstract so tests can fake it.
abstract class NativeApi {
  Future<AppStatus> getStatus();
  Future<String?> takeLaunchAction();
  Future<bool> requestPermissions();
  Future<void> openNotificationAccessSettings();
  Future<void> openAppSettings();
  Future<void> openDefaultAppsSettings();
  Future<bool> requestDefaultSmsRole();

  /// Opens your messaging app, which offers "Set default SMS app" (the
  /// one-tap system dialog) when it isn't the default. False if none opened.
  Future<bool> openMessagingApp();

  /// [full]: re-check every message, not just ones since the last scan.
  Future<ScanResult> scanInbox({bool full = false});

  /// What the running scan or delete is doing right now (empty when idle).
  Future<String> scanProgress();

  /// Deletes the texts waiting to be deleted, first sending [stops] (needs the
  /// default SMS role).
  Future<DeleteResult> deletePending({List<StopReply> stops = const []});

  /// Every STOP reply sent, violators first.
  Future<List<StopRequest>> listStopRequests();

  /// Texts [sender] (as in [StopRequest.sender]) sent after your STOP.
  Future<List<StopViolation>> listViolations(String sender);

  /// STOP replies and violators per month, oldest first.
  Future<List<MonthStops>> monthlyStops();

  /// Opens a web page in the browser.
  Future<void> openUrl(String url);

  /// Starts a text to [to] in the messaging app, with [body] filled in.
  Future<void> composeSms(String to, String body);
  Future<List<SpamEntry>> listSpam();
  Future<void> removeSpam(int id, {bool allowSender = false});

  /// [pendingOnly]: only texts waiting to be deleted (the review screen).
  Future<ExportResult> exportSpam({bool pendingOnly = false});

  /// Allow-lists [sender] and drops its texts that were waiting to be deleted.
  /// Returns how many texts were kept.
  Future<int> allowSender(String sender);
  Future<FilterSettings> getSettings();
  Future<void> updateSettings({
    bool? liveFilter,
    bool? dailyCleanup,
    List<String>? customKeywords,
    List<String>? allowedSenders,
    List<String>? ownerNames,
    bool? sendStopReplies,
    Set<SpamCategory>? categories,
  });
  Future<ClassifyResult> classify(String text, {String? sender});

  /// Old texts (90+ days) in conversations you never replied to, by sender.
  Future<List<PruneGroup>> prunePreview();

  /// Copies those texts from [senders] to the Spam folder and deletes them
  /// (needs the default SMS role).
  Future<DeleteResult> prune(List<String> senders);

  /// Deleted texts that no longer count as spam under the current rules.
  Future<List<SpamEntry>> listRestorable();

  /// How many of those there are (slow: re-checks every deleted entry).
  Future<int> countRestorable();

  /// Marks entries as really spam: they're never offered for restore again.
  Future<void> confirmSpam(List<int> ids);

  /// Puts Spam folder entries back in the inbox (needs the default SMS role).
  /// Returns how many were restored.
  Future<int> restore(List<int> ids);

  /// Senders flagged for political texts, newest first.
  Future<List<FlaggedSender>> listFlagged();

  /// Un-flags [sender] (normalized, as in [FlaggedSender.sender]).
  Future<void> unflagSender(String sender);

  /// Saves a per-sender report (texts per category/status, first and last
  /// date, texts per day, busiest day) to Downloads.
  Future<ExportResult> exportFlagged();

  /// Spam per month and category, as far back as the Spam folder and its
  /// history go (oldest first, empty months included).
  Future<List<MonthStats>> monthlyStats();

  /// The newest texts the last scan looked at, with scores (null: no scan yet).
  Future<ScanDebug?> lastScanDebug();

  /// Saves that as JSON to Downloads.
  Future<ExportResult> exportScanDebug();
}

class MethodChannelNativeApi implements NativeApi {
  static const _channel = MethodChannel('message_killer/native');

  Future<Map<Object?, Object?>> _map(String method, [Object? args]) async =>
      (await _channel.invokeMethod<Map<Object?, Object?>>(method, args)) ??
      const {};

  @override
  Future<AppStatus> getStatus() async =>
      AppStatus.fromMap(await _map('getStatus'));

  @override
  Future<String?> takeLaunchAction() =>
      _channel.invokeMethod<String>('takeLaunchAction');

  @override
  Future<bool> requestPermissions() async =>
      await _channel.invokeMethod<bool>('requestPermissions') ?? false;

  @override
  Future<void> openNotificationAccessSettings() =>
      _channel.invokeMethod('openNotificationAccessSettings');

  @override
  Future<void> openAppSettings() => _channel.invokeMethod('openAppSettings');

  @override
  Future<void> openDefaultAppsSettings() =>
      _channel.invokeMethod('openDefaultAppsSettings');

  @override
  Future<bool> requestDefaultSmsRole() async =>
      await _channel.invokeMethod<bool>('requestDefaultSmsRole') ?? false;

  @override
  Future<bool> openMessagingApp() async =>
      await _channel.invokeMethod<bool>('openMessagingApp') ?? false;

  @override
  Future<ScanResult> scanInbox({bool full = false}) async {
    final m = await _map('scanInbox', {'full': full});
    return ScanResult(
      scanned: (m['scanned'] as num?)?.toInt() ?? 0,
      newlyFiled: (m['newlyFiled'] as num?)?.toInt() ?? 0,
      pending: (m['pending'] as num?)?.toInt() ?? 0,
      texts: (m['texts'] as num?)?.toInt() ?? 0,
      pictureMessages: (m['pictureMessages'] as num?)?.toInt() ?? 0,
      full: m['full'] != false,
    );
  }

  @override
  Future<String> scanProgress() async =>
      await _channel.invokeMethod<String>('scanProgress') ?? '';

  @override
  Future<DeleteResult> deletePending({List<StopReply> stops = const []}) async {
    final m = await _map('deletePending', {
      'stops': [for (final s in stops) s.toMap()],
    });
    return DeleteResult(
      deleted: (m['deleted'] as num?)?.toInt() ?? 0,
      failed: (m['failed'] as num?)?.toInt() ?? 0,
    );
  }

  @override
  Future<List<SpamEntry>> listSpam() async {
    final list =
        await _channel.invokeMethod<List<Object?>>('listSpam') ?? const [];
    return list
        .map((e) => SpamEntry.fromMap(e! as Map<Object?, Object?>))
        .toList();
  }

  @override
  Future<void> removeSpam(int id, {bool allowSender = false}) => _channel
      .invokeMethod('removeSpam', {'id': id, 'allowSender': allowSender});

  @override
  Future<int> allowSender(String sender) async =>
      await _channel.invokeMethod<int>('allowSender', {'sender': sender}) ?? 0;

  @override
  Future<ExportResult> exportSpam({bool pendingOnly = false}) async {
    final m = await _map('exportSpam', {'pendingOnly': pendingOnly});
    return ExportResult(
      count: (m['count'] as num?)?.toInt() ?? 0,
      files: ((m['files'] as List?) ?? const []).cast<String>(),
    );
  }

  @override
  Future<FilterSettings> getSettings() async =>
      FilterSettings.fromMap(await _map('getSettings'));

  @override
  Future<void> updateSettings({
    bool? liveFilter,
    bool? dailyCleanup,
    List<String>? customKeywords,
    List<String>? allowedSenders,
    List<String>? ownerNames,
    bool? sendStopReplies,
    Set<SpamCategory>? categories,
  }) => _channel.invokeMethod('updateSettings', {
    'liveFilter': ?liveFilter,
    'dailyCleanup': ?dailyCleanup,
    'customKeywords': ?customKeywords,
    'ownerNames': ?ownerNames,
    'sendStopReplies': ?sendStopReplies,
    'allowedSenders': ?allowedSenders,
    'categories': ?categories?.map((c) => c.key).toList(),
  });

  @override
  Future<ClassifyResult> classify(String text, {String? sender}) async {
    final m = await _map('classify', {'text': text, 'sender': sender});
    return ClassifyResult(
      score: (m['score'] as num?)?.toDouble() ?? 0,
      spam: m['spam'] == true,
      reasons: ((m['reasons'] as List?) ?? const []).cast<String>(),
      category: SpamCategory.fromKey(m['category']),
    );
  }

  @override
  Future<List<SpamEntry>> listRestorable() async {
    final list =
        await _channel.invokeMethod<List<Object?>>('listRestorable') ??
        const [];
    return list
        .map((e) => SpamEntry.fromMap(e! as Map<Object?, Object?>))
        .toList();
  }

  @override
  Future<List<PruneGroup>> prunePreview() async {
    final list =
        await _channel.invokeMethod<List<Object?>>('prunePreview') ?? const [];
    return list
        .map((e) => PruneGroup.fromMap(e! as Map<Object?, Object?>))
        .toList();
  }

  @override
  Future<DeleteResult> prune(List<String> senders) async {
    final m = await _map('prune', {'senders': senders});
    return DeleteResult(
      deleted: (m['deleted'] as num?)?.toInt() ?? 0,
      failed: (m['failed'] as num?)?.toInt() ?? 0,
    );
  }

  @override
  Future<int> countRestorable() async =>
      await _channel.invokeMethod<int>('countRestorable') ?? 0;

  @override
  Future<void> confirmSpam(List<int> ids) =>
      _channel.invokeMethod('confirmSpam', {'ids': ids});

  @override
  Future<int> restore(List<int> ids) async {
    final m = await _map('restore', {'ids': ids});
    return (m['restored'] as num?)?.toInt() ?? 0;
  }

  @override
  Future<List<FlaggedSender>> listFlagged() async {
    final list =
        await _channel.invokeMethod<List<Object?>>('listFlagged') ?? const [];
    return list
        .map((e) => FlaggedSender.fromMap(e! as Map<Object?, Object?>))
        .toList();
  }

  @override
  Future<void> unflagSender(String sender) =>
      _channel.invokeMethod('unflagSender', {'sender': sender});

  @override
  Future<ExportResult> exportFlagged() async {
    final m = await _map('exportFlagged');
    return ExportResult(
      count: (m['count'] as num?)?.toInt() ?? 0,
      files: ((m['files'] as List?) ?? const []).cast<String>(),
    );
  }

  @override
  Future<List<MonthStats>> monthlyStats() async {
    final rows = await _channel.invokeMethod<List<Object?>>('monthlyStats');
    return MonthStats.fromRows(
      (rows ?? const []).cast<Map<Object?, Object?>>(),
    );
  }

  @override
  Future<ScanDebug?> lastScanDebug() async => ScanDebug.fromJsonString(
    await _channel.invokeMethod<String>('lastScanDebug'),
  );

  @override
  Future<ExportResult> exportScanDebug() async {
    final m = await _map('exportScanDebug');
    return ExportResult(
      count: (m['count'] as num?)?.toInt() ?? 0,
      files: ((m['files'] as List?) ?? const []).cast<String>(),
    );
  }

  @override
  Future<List<StopRequest>> listStopRequests() async {
    final rows = await _channel.invokeMethod<List<Object?>>('listStopRequests');
    return [
      for (final r in rows ?? const [])
        StopRequest.fromMap(r! as Map<Object?, Object?>),
    ];
  }

  @override
  Future<List<StopViolation>> listViolations(String sender) async {
    final rows = await _channel.invokeMethod<List<Object?>>('listViolations', {
      'sender': sender,
    });
    return [
      for (final r in (rows ?? const []).cast<Map<Object?, Object?>>())
        StopViolation(
          DateTime.fromMillisecondsSinceEpoch((r['time'] as num).toInt()),
          r['body'] as String? ?? '',
        ),
    ];
  }

  @override
  Future<List<MonthStops>> monthlyStops() async {
    final rows = await _channel.invokeMethod<List<Object?>>('monthlyStops');
    return [
      for (final r in (rows ?? const []).cast<Map<Object?, Object?>>())
        if ((r['month'] as String? ?? '').split('-') case [final y, final m])
          MonthStops(
            int.parse(y),
            int.parse(m),
            (r['stops'] as num?)?.toInt() ?? 0,
            (r['violators'] as num?)?.toInt() ?? 0,
          ),
    ];
  }

  @override
  Future<void> openUrl(String url) =>
      _channel.invokeMethod('openUrl', {'url': url});

  @override
  Future<void> composeSms(String to, String body) =>
      _channel.invokeMethod('composeSms', {'to': to, 'body': body});
}
