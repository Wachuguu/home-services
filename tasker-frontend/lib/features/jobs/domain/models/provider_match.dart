/// One provider a client can choose, with the full price for this job.
class ProviderMatch {
  final String providerId;
  final String name;
  final String? photoUrl;
  final double rating;
  final int reviews;

  /// Rounded up to whole kilometres. Empty when unknown.
  final int? distanceKm;
  final int priceKes;

  ProviderMatch.fromJson(Map<String, dynamic> json)
      : providerId = json['providerId'],
        name = json['name'],
        photoUrl = json['photoUrl'],
        rating = (json['rating'] as num?)?.toDouble() ?? 0,
        reviews = json['reviews'] ?? 0,
        distanceKm = json['distanceKm'],
        priceKes = json['priceKes'];
}
