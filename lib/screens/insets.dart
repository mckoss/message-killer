import 'package:flutter/widgets.dart';

/// Padding for a scrolling page: [all] on every side, plus room at the
/// bottom for the system navigation bar. Android 15 draws apps behind it, and
/// a list given explicit padding doesn't add that room itself.
EdgeInsets pagePadding(
  BuildContext context, {
  double all = 16,
  double extraBottom = 0,
}) => EdgeInsets.fromLTRB(
  all,
  all,
  all,
  all + extraBottom + MediaQuery.paddingOf(context).bottom,
);
