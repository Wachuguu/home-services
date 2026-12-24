import 'package:flutter/material.dart';
import 'app_colors.dart';

/// The Zeidi look for everything Flutter draws itself: text, dialogs, calendars and fields.
abstract class AppTheme {
  static ThemeData get light {
    OutlineInputBorder line(Color color, [double width = 1.5]) =>
        OutlineInputBorder(borderRadius: BorderRadius.circular(8), borderSide: BorderSide(color: color, width: width));
    return ThemeData(
      useMaterial3: true,
      fontFamily: 'Plus Jakarta Sans',
      scaffoldBackgroundColor: AppColors.page,
      colorScheme: ColorScheme.fromSeed(seedColor: AppColors.teal).copyWith(
        primary: AppColors.teal,
        onPrimary: Colors.white,
        surface: AppColors.card,
        onSurface: AppColors.ink,
        error: AppColors.problem,
        secondaryContainer: AppColors.soft,
        onSecondaryContainer: AppColors.ink,
      ),
      textTheme: const TextTheme(
        bodyLarge: TextStyle(fontSize: 17, height: 1.4),
        bodyMedium: TextStyle(fontSize: 16, height: 1.4),
        bodySmall: TextStyle(fontSize: 14, height: 1.4),
      ).apply(bodyColor: AppColors.ink, displayColor: AppColors.ink),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          foregroundColor: AppColors.teal,
          minimumSize: const Size(48, 48),
          textStyle: const TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 16, fontWeight: FontWeight.w700),
        ),
      ),
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        fillColor: AppColors.card,
        contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 15),
        hintStyle: const TextStyle(color: AppColors.inkSoft),
        helperStyle: const TextStyle(color: AppColors.inkSoft, fontSize: 14),
        errorStyle: const TextStyle(color: AppColors.problem, fontSize: 14),
        errorMaxLines: 4,
        helperMaxLines: 3,
        enabledBorder: line(AppColors.fieldBorder),
        focusedBorder: line(AppColors.teal, 2),
        errorBorder: line(AppColors.problem, 2),
        focusedErrorBorder: line(AppColors.problem, 2),
      ),
      snackBarTheme: const SnackBarThemeData(
        backgroundColor: AppColors.ink,
        contentTextStyle: TextStyle(fontFamily: 'Plus Jakarta Sans', color: Colors.white, fontSize: 16),
      ),
      bottomNavigationBarTheme: const BottomNavigationBarThemeData(
        backgroundColor: AppColors.card,
        selectedItemColor: AppColors.teal,
        unselectedItemColor: AppColors.inkSoft,
        selectedLabelStyle: TextStyle(fontSize: 14, fontWeight: FontWeight.w800),
        unselectedLabelStyle: TextStyle(fontSize: 14),
        type: BottomNavigationBarType.fixed,
      ),
    );
  }
}
