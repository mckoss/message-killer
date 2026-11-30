import 'package:flutter/material.dart';

import '../format.dart';
import '../native_api.dart';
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
                                '${violators == 0 ? 'None has texted you since.' : '${plural(violators, 'sender')} kept texting anyway (an "unsubscribed" confirmation doesn\'t count).'}',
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
    final ignored = request.violations > 0;
    return ListTile(
      leading: Icon(
        ignored ? Icons.report : Icons.do_not_disturb_on_outlined,
        color: ignored ? error : null,
      ),
      title: Text(displaySender(request.address)),
      subtitle: Text(
        '${request.keyword} sent ${formatShortDate(request.sentAt)}'
        '${request.failed ? ' · failed to send' : ''}'
        '${ignored ? ' · texted ${plural(request.violations, 'time')} since, last ${formatShortDate(request.lastViolation!)}' : ''}',
        style: ignored || request.failed
            ? TextStyle(color: error, fontWeight: FontWeight.w600)
            : null,
      ),
      trailing: ignored ? const Icon(Icons.chevron_right) : null,
      onTap: ignored
          ? () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => _ViolationsScreen(api: api, request: request),
              ),
            )
          : null,
    );
  }
}

class _ViolationsScreen extends StatefulWidget {
  const _ViolationsScreen({required this.api, required this.request});

  final NativeApi api;
  final StopRequest request;

  @override
  State<_ViolationsScreen> createState() => _ViolationsScreenState();
}

class _ViolationsScreenState extends State<_ViolationsScreen> {
  List<StopViolation>? _texts;

  @override
  void initState() {
    super.initState();
    widget.api.listViolations(widget.request.sender).then((t) {
      if (mounted) setState(() => _texts = t);
    });
  }

  @override
  Widget build(BuildContext context) {
    final texts = _texts;
    final r = widget.request;
    return Scaffold(
      appBar: AppBar(title: Text(displaySender(r.address))),
      body: texts == null
          ? const LoadingView('Loading texts…')
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Text(
                  'You replied ${r.keyword} on ${formatFullDate(r.sentAt)}. '
                  'Texts since then:',
                ),
                const SizedBox(height: 8),
                for (final t in texts)
                  Card(
                    child: ListTile(
                      title: Text(formatFullDate(t.time)),
                      subtitle: SelectableText(t.body),
                    ),
                  ),
              ],
            ),
    );
  }
}
