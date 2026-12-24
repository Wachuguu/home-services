/// The logged-in person's own profile.
class User {
  final String id;
  final String email;
  final String fullName;
  final String phoneNumber;
  final String role;
  final double? latitude;
  final double? longitude;
  final String? address;
  final bool? isAvailable;
  final bool phoneVerified;

  /// For a provider: an admin checked them, so clients can find them.
  final bool approved;
  final double? rating;
  final int? totalReviews;

  User({
    required this.id,
    required this.email,
    required this.fullName,
    required this.phoneNumber,
    required this.role,
    this.latitude,
    this.longitude,
    this.address,
    this.isAvailable,
    this.phoneVerified = false,
    this.approved = false,
    this.rating,
    this.totalReviews,
  });

  factory User.fromJson(Map<String, dynamic> json) {
    return User(
      id: json['id'] ?? '',
      email: json['email'] ?? '',
      fullName: json['fullName'] ?? '',
      phoneNumber: json['phoneNumber'] ?? '',
      role: json['role'] ?? '',
      latitude: json['latitude']?.toDouble(),
      longitude: json['longitude']?.toDouble(),
      address: json['address'],
      isAvailable: json['isAvailable'],
      phoneVerified: json['phoneVerified'] ?? false,
      approved: json['approved'] ?? false,
      rating: json['rating']?.toDouble(),
      totalReviews: json['totalReviews'],
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'email': email,
      'fullName': fullName,
      'phoneNumber': phoneNumber,
      'role': role,
      'latitude': latitude,
      'longitude': longitude,
      'address': address,
      'isAvailable': isAvailable,
      'phoneVerified': phoneVerified,
      'approved': approved,
      'rating': rating,
      'totalReviews': totalReviews,
    };
  }
}
