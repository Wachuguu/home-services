import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/features/jobs/domain/models/job.dart';

void main() {
  test('reads a job from the server, with ISO dates', () {
    final job = Job.fromJson({
      'id': 'a1',
      'clientId': 'c1',
      'clientName': 'Alice Client',
      'categoryId': 3,
      'categoryName': 'House cleaning',
      'title': 'Clean two rooms',
      'status': 'REQUESTED',
      'latitude': -1.39,
      'longitude': 36.75,
      'estimatedCost': 1500,
      'scheduledAt': '2026-12-28T09:00:00+03:00',
      'createdAt': '2026-12-24T09:30:00Z',
    });

    expect(job.categoryId, '3');
    expect(job.estimatedCost, 1500);
    expect(job.scheduledAt!.toUtc(), DateTime.utc(2026, 12, 28, 6));
    expect(job.providerId, isNull);
  });
}
