import 'package:flutter/material.dart' show TimeOfDay;

/// The server speaks UTC, and people in Kenya read Kenyan time, also when a phone is set to another zone.
/// Kenya is always 3 hours ahead of UTC and has no summer time.
const _ahead = Duration(hours: 3);

const _days = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
const _months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/// For example "Wed 6 Jan, 10:00".
String kenyaTime(DateTime time) {
  final t = time.toUtc().add(_ahead);
  String two(int n) => n.toString().padLeft(2, '0');
  return '${_days[t.weekday - 1]} ${t.day} ${_months[t.month - 1]}, ${two(t.hour)}:${two(t.minute)}';
}

/// Only the hour, for example "10:00".
String kenyaHour(DateTime time) => kenyaTime(time).split(', ').last;

/// The moment someone means when they pick this day and hour in Kenya.
DateTime fromKenya(DateTime day, TimeOfDay time) =>
    DateTime.utc(day.year, day.month, day.day, time.hour, time.minute).subtract(_ahead);
