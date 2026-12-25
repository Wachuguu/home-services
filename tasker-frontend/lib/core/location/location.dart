import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:geolocator/geolocator.dart';
import '../config/demo.dart';

/// Where this phone is, once. The app never follows anyone.
class Place {
  const Place(this.latitude, this.longitude, this.accuracyM);
  Place.fromJson(Map<String, dynamic> json) : this(json['latitude'], json['longitude'], json['accuracyM']);

  final double latitude, longitude, accuracyM;

  Map<String, dynamic> toJson() => {'latitude': latitude, 'longitude': longitude, 'accuracyM': accuracyM};
}

/// Asks the phone, and the person the first time. Null when it is not allowed, switched off or too slow. Tests replace this.
final placeFinderProvider = Provider<Future<Place?> Function()>((ref) => () async {
      if (Demo.on) return const Place(-1.3958, 36.762, 10); // nobody's real place
      try {
        var allowed = await Geolocator.checkPermission();
        if (allowed == LocationPermission.denied) allowed = await Geolocator.requestPermission();
        if (allowed != LocationPermission.always && allowed != LocationPermission.whileInUse) return null;
        final place = await Geolocator.getCurrentPosition(
            locationSettings: const LocationSettings(accuracy: LocationAccuracy.high, timeLimit: Duration(seconds: 15)));
        return Place(place.latitude, place.longitude, place.accuracy);
      } catch (_) {
        return null;
      }
    });
