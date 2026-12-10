import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../format.dart';
import '../native_api.dart';
import 'insets.dart';
import 'loading_view.dart';

/// Senders you replied STOP to, with the ones that kept texting first.
class StopRepliesScreen extends StatefulWidget {
  const StopRepliesScreen({super.key, required this.api});

  final NativeApi api;

  @override
  State<StopRepliesScreen> createState() => _StopRepliesScreenState();
}

class _StopRepliesScreenState extends State<StopRepliesScreen> {
  List<StopRequest>? _requests;

  @override
  void initState() {
    super.initState();
    widget.api.listStopRequests().then((r) {
      if (mounted) setState(() => _requests = r);
    });
  }

  @override
  Widget build(BuildContext context) {
    final requests = _requests;
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('STOP replies')),
      body: requests == null
          ? const LoadingView('Loading your STOP replies…')
          : ListView.separated(
              itemCount: requests.length + 1,
              separatorBuilder: (_, _) => const Divider(height: 1),
              itemBuilder: (context, i) {
                if (i == 0) {
                  final violators = requests
                      .where((r) => r.violations > 0)
                      .length;
                  return Padding(
                    padding: const EdgeInsets.all(16),
                    child: Text(
                      requests.isEmpty
                          ? 'No STOP replies yet. Turn on "Reply STOP before deleting" '
                                'on the review screen when you clean up.'
                          : 'You replied STOP to ${plural(requests.length, 'sender')}. '
                                '${violators == 0 ? 'None has texted you after the 10-business-day window.' : '${plural(violators, 'sender')} kept texting after the 10-business-day window senders get to honor a STOP.'} '
                                'Tap a sender for the full record.',
                      style: theme.textTheme.bodyMedium,
                    ),
                  );
                }
                return _RequestTile(api: widget.api, request: requests[i - 1]);
              },
            ),
    );
  }
}

class _RequestTile extends StatelessWidget {
  const _RequestTile({required this.api, required this.request});

  final NativeApi api;
  final StopRequest request;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final error = theme.colorScheme.error;
    final r = request;
    final ignored = r.violations > 0;
    return ListTile(
      leading: Icon(
        ignored ? Icons.report : Icons.do_not_disturb_on_outlined,
        color: ignored ? error : null,
      ),
      title: Text(displaySender(r.address)),
      subtitle: Text(
        '${r.keyword} sent ${formatShortDate(r.sentAt)}'
        '${r.failed ? ' · failed to send' : ''}'
        '${ignored ? ' · ${plural(r.violations, 'text')} after the window, last ${formatShortDate(r.lastViolation!)}' : ''}'
        '${!ignored && r.earlyTexts > 0 ? ' · ${plural(r.earlyTexts, 'text')} within the window' : ''}',
        style: ignored || r.failed
            ? TextStyle(color: error, fontWeight: FontWeight.w600)
            : null,
      ),
      trailing: const Icon(Icons.chevron_right),
      onTap: () => Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (_) => StopEvidenceScreen(api: api, request: r),
        ),
      ),
    );
  }
}

/// The record for one sender: what they sent, your reply, and what they sent
/// after it, plus where to report a violation.
class StopEvidenceScreen extends StatefulWidget {
  const StopEvidenceScreen({
    super.key,
    required this.api,
    required this.request,
  });

  final NativeApi api;
  final StopRequest request;

  @override
  State<StopEvidenceScreen> createState() => _StopEvidenceScreenState();
}

class _StopEvidenceScreenState extends State<StopEvidenceScreen> {
  List<StopViolation>? _texts;

  StopRequest get _r => widget.request;

  @override
  void initState() {
    super.initState();
    widget.api.listViolations(_r.sender).then((t) {
      if (mounted) setState(() => _texts = t);
    });
  }

  bool _late(StopViolation t) => t.time.isAfter(_r.graceEndsAt);

  /// Plain-text record to paste into a complaint form or an email.
  String _report(List<StopViolation> texts) {
    final b = StringBuffer()
      ..writeln('Unwanted texts after an opt-out request')
      ..writeln('Sender: ${_r.address}')
      ..writeln();
    if (_r.originalBody != null) {
      b
        ..writeln(
          '1. Their text, received ${formatFullDate(_r.originalTime!)}:',
        )
        ..writeln(_r.originalBody)
        ..writeln();
    }
    b
      ..writeln(
        '${_r.originalBody != null ? '2' : '1'}. My reply "${_r.keyword}", sent ${formatFullDate(_r.sentAt)}'
        '${_r.statusAt == null ? '' : ' (${_r.failed ? 'failed' : 'sent'} per the phone network at ${formatFullDate(_r.statusAt!)})'}.',
      )
      ..writeln(
        '   The FCC gives senders 10 business days to honor an opt-out '
        '(through ${formatFullDate(_r.graceEndsAt)} here).',
      )
      ..writeln();
    final late = texts.where(_late).toList().reversed;
    final early = texts.where((t) => !_late(t)).toList().reversed;
    if (late.isNotEmpty) {
      b.writeln('Texts received after that window:');
      for (final t in late) {
        b
          ..writeln('- ${formatFullDate(t.time)}:')
          ..writeln('  ${t.body.replaceAll('\n', '\n  ')}');
      }
      b.writeln();
    }
    if (early.isNotEmpty) {
      b.writeln('Texts received within the window:');
      for (final t in early) {
        b
          ..writeln('- ${formatFullDate(t.time)}:')
          ..writeln('  ${t.body.replaceAll('\n', '\n  ')}');
      }
    }
    return b.toString().trimRight();
  }

  @override
  Widget build(BuildContext context) {
    final texts = _texts;
    final theme = Theme.of(context);
    final late = texts?.where(_late).toList() ?? const [];
    return Scaffold(
      appBar: AppBar(
        title: Text(displaySender(_r.address)),
        actions: [
          if (texts != null)
            IconButton(
              tooltip: 'Copy the record',
              icon: const Icon(Icons.copy),
              onPressed: () {
                Clipboard.setData(ClipboardData(text: _report(texts)));
                ScaffoldMessenger.of(
                  context,
                ).showSnackBar(const SnackBar(content: Text('Record copied')));
              },
            ),
        ],
      ),
      body: texts == null
          ? const LoadingView('Loading the record…')
          : ListView(
              padding: pagePadding(context),
              children: [
                _Step(
                  number: 1,
                  title: _r.originalTime == null
                      ? 'Their text'
                      : 'Their text, ${formatFullDate(_r.originalTime!)}',
                  body: _r.originalBody ?? 'Not recorded (this reply was sent before Message Killer kept it).',
                ),
                _Step(
                  number: 2,
                  title:
                      'You replied "${_r.keyword}", ${formatFullDate(_r.sentAt)}',
                  body: switch ((_r.failed, _r.statusAt)) {
                    (true, final at) =>
                      'The phone network reported it failed${at == null ? '' : ' (${formatFullDate(at)})'}, so this sender may not have received it.',
                    (false, final at?) =>
                      'Sent: confirmed by the phone network ${formatFullDate(at)}.',
                    _ => 'Handed to the phone network.',
                  },
                ),
                _Step(
                  number: 3,
                  title: 'Texts since',
                  body:
                      'Senders get 10 business days to honor a STOP (an FCC rule), '
                      'through ${formatFullDate(_r.graceEndsAt)} here. Texts after '
                      'that are violations. One "you\'ve been unsubscribed" '
                      'confirmation is allowed and isn\'t listed.',
                ),
                if (texts.isEmpty)
                  const Padding(
                    padding: EdgeInsets.only(left: 40, bottom: 8),
                    child: Text('None. They stopped.'),
                  ),
                for (final t in texts)
                  Card(
                    margin: const EdgeInsets.only(left: 40, bottom: 8),
                    color: _late(t) ? theme.colorScheme.errorContainer : null,
                    child: ListTile(
                      title: Text(
                        '${formatFullDate(t.time)}${_late(t) ? ' · violation' : ' · within the window'}',
                        style: _late(t)
                            ? TextStyle(
                                color: theme.colorScheme.onErrorContainer,
                                fontWeight: FontWeight.bold,
                              )
                            : null,
                      ),
                      subtitle: SelectableText(t.body),
                    ),
                  ),
                if (late.isNotEmpty) ...[
                  const SizedBox(height: 16),
                  _ReportSection(
                    api: widget.api,
                    sender: _r.address,
                    latest: late.first,
                    report: _report(texts),
                  ),
                ],
              ],
            ),
    );
  }
}

class _Step extends StatelessWidget {
  const _Step({required this.number, required this.title, required this.body});

  final int number;
  final String title;
  final String body;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          CircleAvatar(radius: 14, child: Text('$number')),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: theme.textTheme.titleSmall),
                const SizedBox(height: 2),
                SelectableText(body),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Where to report a sender that ignored a STOP (US agencies and carriers).
class _ReportSection extends StatelessWidget {
  const _ReportSection({
    required this.api,
    required this.sender,
    required this.latest,
    required this.report,
  });

  final NativeApi api;
  final String sender;
  final StopViolation latest;
  final String report;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    Widget link(String title, String subtitle, String url) => ListTile(
      contentPadding: EdgeInsets.zero,
      title: Text(title),
      subtitle: Text('$subtitle\n$url'),
      isThreeLine: true,
      trailing: const Icon(Icons.open_in_new),
      onTap: () => api.openUrl(url),
    );
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Report this sender', style: theme.textTheme.titleMedium),
            const SizedBox(height: 4),
            Text(
              'Copy the record first (copy icon above) to paste into a complaint.',
              style: theme.textTheme.bodySmall,
            ),
            ListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text('Forward to 7726 (SPAM)'),
              subtitle: const Text(
                'Free on all major US carriers. Your carrier replies asking for '
                'the sender\'s number; reply with it. Carriers can block the sender.',
              ),
              isThreeLine: true,
              trailing: const Icon(Icons.send),
              onTap: () => api.composeSms('7726', latest.body),
            ),
            link(
              'FCC consumer complaint',
              'Phone → Unwanted calls/texts. The FCC enforces opt-out rules for texts.',
              'https://consumercomplaints.fcc.gov',
            ),
            link(
              'FTC',
              'Report unwanted or scam texts.',
              'https://reportfraud.ftc.gov',
            ),
            link(
              'Washington State Attorney General',
              'Consumer complaint. State law restricts unsolicited commercial texts.',
              'https://www.atg.wa.gov/file-complaint',
            ),
            const SizedBox(height: 4),
            Text(
              'Political campaign texts are partly exempt from these rules (for '
              'example, texts typed by a person rather than sent automatically), '
              'but carriers act on 7726 reports either way. This isn\'t legal advice.',
              style: theme.textTheme.bodySmall,
            ),
            Text('Sender: $sender', style: theme.textTheme.bodySmall),
          ],
        ),
      ),
    );
  }
}
