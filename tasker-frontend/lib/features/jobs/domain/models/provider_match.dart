class ProviderMatch {
  final String providerId;
  final String fullName;
  final double distanceKm;
  final double rating;
  final int totalReviews;
  /// The lowest price this provider asks for the service.
  final int? priceKes;
  final String? profileImageUrl;

  const ProviderMatch({
    required this.providerId,
    required this.fullName,
    required this.distanceKm,
    required this.rating,
    required this.totalReviews,
    this.priceKes,
    this.profileImageUrl,
  });

  String get id => providerId;

  factory ProviderMatch.fromJson(Map<String, dynamic> json) {
    return ProviderMatch(
      providerId: json['providerId']?.toString() ?? '',
      fullName: json['fullName'] ?? '',
      distanceKm: (json['distanceKm'] as num?)?.toDouble() ?? 0.0,
      rating: (json['rating'] as num?)?.toDouble() ?? 0.0,
      totalReviews: (json['totalReviews'] as num?)?.toInt() ?? 0,
      priceKes: (json['priceKes'] as num?)?.toInt(),
      profileImageUrl: json['profileImageUrl'],
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'providerId': providerId,
      'fullName': fullName,
      'distanceKm': distanceKm,
      'rating': rating,
      'totalReviews': totalReviews,
      'priceKes': priceKes,
      'profileImageUrl': profileImageUrl,
    };
  }
}
