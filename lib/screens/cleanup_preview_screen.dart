import 'package:flutter/material.dart';

import '../format.dart';
import '../native_api.dart';
import 'loading_view.dart';
import 'allow_sender.dart';
import 'confidence.dart';
import 'export_action.dart';
import 'spam_folder_screen.dart';

/// Lists exactly which texts a cleanup will delete. Pops with the STOP
/// replies to send (possibly none) to proceed, or null to cancel.
class CleanupPreviewScreen extends StatefulWidget {
  const CleanupPreviewScreen({
    super.key,
    required this.api,
    required this.status,
    this.scan,
  });

  final NativeApi api;
  final AppStatus status;
  final ScanResult? scan;

  @override
  State<CleanupPreviewScreen> createState() => _CleanupPreviewScreenState();
}

class _CleanupPreviewScreenState extends State<CleanupPreviewScreen> {
  List<SpamEntry>? _pending;

  /// The global "reply STOP before deleting" setting.
  bool _sendStops = false;

  /// Senders you switched off a STOP reply for.
  final _skip = <String>{};

  @override
  void initState() {
    super.initState();
    _load();
    widget.api.getSettings().then((s) {
      if (mounted) setState(() => _sendStops = s.sendStopReplies);
    });
  }

  Future<void> _load() async {
    final all = await widget.api.listSpam();
    if (!mounted) return;
    setState(
      () => _pending =
          all.where((e) => e.status == SpamStatus.pendingDelete).toList()
            ..sort(SpamEntry.leastSureFirst),
    );
  }

  /// Senders with an opt-out footer you haven't sent STOP to yet, with the
  /// word to reply (one reply per sender, however many texts).
  Map<String, String> _stoppable(List<SpamEntry> pending) => {
    for (final e in pending)
      if (e.stopKeyword != null && e.stopSentAt == null)
        e.sender: e.stopKeyword!,
  };

  /// One reply per sender, with that sender's newest text as the evidence
  /// of what prompted it.
  List<StopReply> _replies(List<SpamEntry> pending) {
    if (!_sendStops) return const [];
    final newest = <String, SpamEntry>{};
    for (final e in pending) {
      if (e.stopKeyword == null || e.stopSentAt != null) continue;
      if (_skip.contains(e.sender)) continue;
      final seen = newest[e.sender];
      if (seen == null || e.messageTime.isAfter(seen.messageTime)) {
        newest[e.sender] = e;
      }
    }
    return [
      for (final e in newest.values)
        StopReply(
          e.sender,
          e.stopKeyword!,
          originalBody: e.body,
          originalTime: e.messageTime,
        ),
    ];
  }

  Future<void> _setSendStops(bool on) async {
    setState(() => _sendStops = on);
    await widget.api.updateSettings(sendStopReplies: on);
  }

  Future<void> _open(SpamEntry entry) async {
    final removed = await Navigator.of(context).push<bool>(
      MaterialPageRoute(
        builder: (_) => SpamEntryScreen(api: widget.api, entry: entry),
      ),
    );
    if (removed == true) await _load();
  }

  @override
  Widget build(BuildContext context) {
    final pending = _pending;
    final theme = Theme.of(context);
    final count = pending?.length ?? 0;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Review before deleting'),
        actions: [ExportSpamButton(api: widget.api, pendingOnly: true)],
      ),
      body: pending == null
          ? const LoadingView('Loading texts to review…')
          : ListView.separated(
              itemCount: pending.length + 1,
              separatorBuilder: (_, _) => const Divider(height: 1),
              itemBuilder: (context, index) {
                if (index == 0) {
                  return Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          pending.isEmpty
                              ? 'Nothing left to delete.'
                              : '${widget.scan == null ? '' : '${widget.scan!.summary}. '}'
                                    '${plural(count, 'text')} will be deleted from your inbox '
                                    '(copies stay in the Spam folder for ${widget.status.retentionDays} days). '
                                    'Tap a text to see why; the shield always allows its sender.',
                          style: theme.textTheme.bodyMedium,
                        ),
                        if (_stoppable(pending).isNotEmpty) ...[
                          const SizedBox(height: 8),
                          _stopSwitch(pending),
                        ],
                        if (pending.isNotEmpty) ...[
                          const SizedBox(height: 12),
                          ConfidenceSummary(pending),
                          const SizedBox(height: 4),
                          Text(
                            'Least sure first: check the yellow ones for mistakes.',
                            style: theme.textTheme.bodySmall,
                          ),
                        ],
                      ],
                    ),
                  );
                }
                final entry = pending[index - 1];
                return ListTile(
                  title: Text(
                    displaySender(entry.sender),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  subtitle: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      ?_stopNote(entry),
                      confidenceSubtitle(context, entry),
                    ],
                  ),
                  leading: Text(formatShortDate(entry.messageTime)),
                  trailing: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (_sendStops &&
                          entry.stopKeyword != null &&
                          entry.stopSentAt == null)
                        _stopToggle(entry),
                      IconButton(
                        tooltip: 'Allow sender',
                        icon: const Icon(Icons.verified_user_outlined),
                        onPressed: () async {
                          if (await confirmAllowSender(
                            context,
                            widget.api,
                            entry,
                          )) {
                            await _load();
                          }
                        },
                      ),
                    ],
                  ),
                  onTap: () => _open(entry),
                );
              },
            ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'Message Killer briefly becomes your default SMS app to delete, then '
                'helps you switch back to ${widget.status.messagingAppName}.'
                '${switch (pending == null ? 0 : _replies(pending).length) {
                  0 => '',
                  final n => ' Replies STOP to ${plural(n, 'sender')} first.',
                }}',
                style: theme.textTheme.bodySmall,
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: () => Navigator.pop(context),
                      child: const Text('Cancel'),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: FilledButton(
                      onPressed: count == 0
                          ? null
                          : () => Navigator.pop(context, _replies(pending!)),
                      child: Text('Delete $count'),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _stopSwitch(List<SpamEntry> pending) {
    final senders = _stoppable(pending).length;
    final replying = _replies(pending).length;
    return Card(
      margin: EdgeInsets.zero,
      child: SwitchListTile(
        title: const Text('Reply STOP before deleting'),
        subtitle: Text(
          _sendStops
              ? 'Replying to $replying of ${plural(senders, 'sender')} (STOP or END, as each asks). '
                    'Tap the stop sign on a text to skip.'
              : '${plural(senders, 'sender')} offer an opt-out. Reply and track who keeps texting.',
        ),
        value: _sendStops,
        onChanged: _setSendStops,
      ),
    );
  }

  Widget _stopToggle(SpamEntry entry) {
    final skipped = _skip.contains(entry.sender);
    return IconButton(
      tooltip: skipped
          ? 'Reply ${entry.stopKeyword} to this sender'
          : 'Don\'t reply ${entry.stopKeyword} to this sender',
      isSelected: !skipped,
      icon: const Icon(Icons.do_not_disturb_off_outlined),
      selectedIcon: Icon(
        Icons.do_not_disturb_on,
        color: Theme.of(context).colorScheme.error,
      ),
      onPressed: () => setState(() {
        skipped ? _skip.remove(entry.sender) : _skip.add(entry.sender);
      }),
    );
  }

  /// "Will reply STOP", or a warning that the sender ignored an earlier STOP.
  Widget? _stopNote(SpamEntry entry) {
    final theme = Theme.of(context);
    final sentAt = entry.stopSentAt;
    if (sentAt != null && entry.messageTime.isAfter(sentAt)) {
      return Text(
        'Ignored your STOP (sent ${formatShortDate(sentAt)})',
        style: theme.textTheme.labelMedium?.copyWith(
          color: theme.colorScheme.error,
          fontWeight: FontWeight.bold,
        ),
      );
    }
    if (!_sendStops || entry.stopKeyword == null || sentAt != null) {
      return null;
    }
    return Text(
      _skip.contains(entry.sender)
          ? 'Won\'t reply ${entry.stopKeyword}'
          : 'Will reply ${entry.stopKeyword}',
      style: theme.textTheme.labelMedium,
    );
  }
}
