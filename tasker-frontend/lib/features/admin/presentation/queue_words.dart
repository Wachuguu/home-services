import '../../../core/utils/money.dart';

/// Plain words for what waits for an admin.
const caseTitles = {
  'HELD_PAYOUT': 'Payout check',
  'DISPUTE': 'Problem with the work',
  'SAFETY': 'Safety report',
  'CLIENT_ABSENT': 'Client not there',
  'LATE_FEE': 'Late cancelling fee',
  'NOBODY_ARRIVED': 'Nobody arrived',
  'NO_QUOTE': 'Left without a price',
  'RETURN_FAILED': 'Return visit failed',
  'CASH_REQUEST': 'Asked for cash',
  'MANY_DECLINES': 'Clients often say no to the price',
  'ODD_REQUEST': 'Odd request from a client',
  'NOT_FINISHED': 'Never marked finished',
};

const stopReasons = {
  'NEW_PROVIDER': ('New provider', 'First 3 payments'),
  'FAST': ('Finished', 'Very fast'),
  'NOT_INFORMED': ('Client was told', 'Not proven'),
  'OPEN_CASE': ('Another case', 'Still open'),
  'ADMIN': ('Started or finished', 'By an admin'),
};

String problemWords(String kind) => switch (kind) {
      'NOT_FINISHED' => 'Work not finished',
      'BROKEN' => 'Something is broken',
      'CASH' => 'Asked for cash',
      'UNSAFE' => 'Client felt unsafe',
      _ => 'Problem with the work',
    };

String locationWords(Map<String, dynamic> check) => switch (check['result']) {
      'OK' => check['distanceM'] == null ? 'At the place' : '${check['distanceM']} m away',
      'MISMATCH' => 'Far away${check['distanceM'] == null ? '' : ', ${check['distanceM']} m'}',
      _ => 'Missing',
    };

/// The title of one line in the list, and where it opens. No address: it is decided on the list itself.
(String, String?) queueLine(Map<String, dynamic> it) {
  final id = it['id'];
  final money = it['amountKes'] == null ? '' : ', ${kes(it['amountKes'])}';
  final failed = it['reasons'] == 'FAILED' ? 'failed' : 'is unclear';
  return switch (it['kind']) {
    'APPLICATION' => ('New provider: ${it['name']}', '/admin/providers/$id'),
    'PAYOUT_NUMBER' => ('Lost number: ${it['name']}', '/admin/payout-numbers/$id'),
    'APPROVAL' => ('Agree?$money', '/admin/approvals/$id'),
    'PAYMENT' => ('Payment is unclear$money', '/admin/money/payments/$id'),
    'REFUND' => ('Refund $failed$money', '/admin/money/refunds/$id'),
    'PAYOUT' => ('Payout $failed$money', '/admin/money/payouts/$id'),
    'DIFFERENCE' => ('The nightly check found something', null),
    'SUSPENDED' => ('Stopped provider still has a job', '/admin/jobs/${it['jobId']}'),
    _ => ('${caseTitles[it['kind']] ?? 'Look into this'}$money', '/admin/cases/$id'),
  };
}
