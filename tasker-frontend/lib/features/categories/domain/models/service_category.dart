import 'package:flutter/material.dart';

typedef ServiceSize = ({int id, String name});
typedef ServiceQuestion = ({int id, String text, List<String> choices});

/// A service clients can book now.
class ServiceCategory {
  final String id;
  final String name;
  final String description;
  final String iconName;

  /// The lowest price today. Empty when nobody offers this service.
  final int? fromKes;

  /// FIXED by size, HOURLY, or QUOTE after a look (docs/DECISIONS.md, A-19).
  final String pricingType;
  final List<ServiceSize> sizes;

  /// What this service needs to know before booking.
  final List<ServiceQuestion> questions;

  ServiceCategory({
    required this.id,
    required this.name,
    required this.description,
    required this.iconName,
    this.fromKes,
    this.pricingType = 'FIXED',
    this.sizes = const [],
    this.questions = const [],
  });

  factory ServiceCategory.fromJson(Map<String, dynamic> json) {
    return ServiceCategory(
      id: json['id']?.toString() ?? '',
      name: json['name'] ?? '',
      description: json['description'] ?? '',
      iconName: json['iconName'] ?? '',
      fromKes: (json['fromKes'] as num?)?.toInt(),
      pricingType: json['pricingType'] ?? 'FIXED',
      sizes: [for (final size in json['sizes'] ?? []) (id: size['id'] as int, name: size['name'] as String)],
      questions: [
        for (final q in json['questions'] ?? [])
          (id: q['id'] as int, text: q['text'] as String, choices: List<String>.from(q['choices'] ?? []))
      ],
    );
  }

  static IconData getIconData(String iconName) {
    switch (iconName) {
      case 'plumbing': return Icons.plumbing;
      case 'landscaping': return Icons.grass;
      case 'laundry': return Icons.local_laundry_service;
      case 'furniture_assembly': return Icons.chair;
      case 'mounting': return Icons.handyman;
      case 'electrical': return Icons.electrical_services;
      case 'moving': return Icons.local_shipping;
      case 'carpentry': return Icons.carpenter;
      case 'painting': return Icons.format_paint;
      case 'appliance_repair': return Icons.kitchen;
      case 'cleaning': return Icons.cleaning_services;
      case 'roofing': return Icons.roofing;
      case 'pest_control': return Icons.pest_control;
      default: return Icons.home_repair_service;
    }
  }
}
