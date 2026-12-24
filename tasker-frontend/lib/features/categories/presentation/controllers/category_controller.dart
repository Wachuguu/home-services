import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/network/api_error.dart';
import '../../../categories/domain/models/service_category.dart';
import '../../data/datasources/category_remote_ds.dart';

/// The list of services, shared by the home, services and booking screens.
class CategoryController extends AsyncNotifier<List<ServiceCategory>> {
  @override
  Future<List<ServiceCategory>> build() async {
    return fetchCategories();
  }

  Future<List<ServiceCategory>> fetchCategories() async {
    try {
      return await ref.read(categoryRemoteDsProvider).getCategories();
    } on DioException catch (e) {
      throw ApiError.from(e);
    } catch (e) {
      throw ApiError.from(e);
    }
  }
}

final categoryControllerProvider =
    AsyncNotifierProvider<CategoryController, List<ServiceCategory>>(
        () => CategoryController());
