import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/core/utils/money.dart';
import 'package:tasker_frontend/features/jobs/domain/models/job.dart';

import 'support/fake_server.dart';

/// Reading jobs from the server, and showing money.
void main() {
  test('reads a job from the server', () {
    final job = Job.fromJson({...testJob, 'startsAt': '2027-01-06T10:00:00+03:00'});
    expect(job.title, 'House cleaning, 1 bedroom');
    expect(job.startsAt.toUtc(), DateTime.utc(2027, 1, 6, 7));
    expect(job.steps, {'CHOOSE_PROVIDER', 'CANCEL'});
    expect(job.priceKes, isNull);
  });

  test('money has commas', () {
    expect([kes(300), kes(2500), kes(1000000)], ['KES 300', 'KES 2,500', 'KES 1,000,000']);
  });
}
