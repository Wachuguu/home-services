
import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:image_picker/image_picker.dart';
import '../../app/theme/app_colors.dart';
import '../../features/demo/demo.dart';
import '../../shared/widgets/look.dart';
import '../config/demo.dart';
import '../network/api_error.dart';
import '../network/dio_client.dart';

typedef PhotoPicker = Future<Uint8List?> Function(ImageSource from);

/// Makes the photo small enough for a slow connection. The server cleans it again. Tests replace this.
final photoPickerProvider = Provider<PhotoPicker>((ref) => (from) async {
      final photo = await ImagePicker().pickImage(source: from, maxWidth: 1600, maxHeight: 1600, imageQuality: 75);
      return photo?.readAsBytes();
    });

/// Asks for one photo. Returns null when the person changed their mind.
Future<Uint8List?> askForPhoto(BuildContext context, WidgetRef ref) async {
  if (Demo.on) return demoPhoto();
  var from = ImageSource.gallery;
  if (!kIsWeb) { // a browser asks this by itself
    final chosen = await showModalBottomSheet<ImageSource>(
      context: context,
      shape: const RoundedRectangleBorder(),
      builder: (context) => SafeArea(
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          ListTile(leading: const Icon(Icons.photo_camera_outlined), title: const Text('Take a photo'), onTap: () => Navigator.pop(context, ImageSource.camera)),
          ListTile(leading: const Icon(Icons.photo_outlined), title: const Text('Choose a photo'), onTap: () => Navigator.pop(context, ImageSource.gallery)),
        ]),
      ),
    );
    if (chosen == null) return null;
    from = chosen;
  }
  try {
    return await ref.read(photoPickerProvider)(from);
  } catch (_) {
    if (context.mounted) showMessage(context, 'We could not open the photo. Check that the app may use your camera and photos.');
    return null;
  }
}

/// Sends one photo. The wait is longer than usual, because a photo takes time on a slow connection.
///
/// With [fields] it is a whole form, and the photo may be missing.
Future<void> sendPhoto(Dio dio, String path, Uint8List? photo, {Map<String, dynamic>? query, Map<String, String> fields = const {}}) async {
  try {
    await dio.post(path,
        queryParameters: query,
        data: FormData.fromMap({...fields, if (photo != null) 'file': MultipartFile.fromBytes(photo, filename: 'photo.jpg')}),
        options: Options(sendTimeout: const Duration(seconds: 90), receiveTimeout: const Duration(seconds: 60)));
  } on DioException catch (e) {
    if (e.response?.statusCode == 413) throw const ApiError('This photo is too large. Try another one.');
    throw ApiError.from(e);
  }
}

/// Asks for one photo as proof. It is sent later, together with the rest.
class PhotoCard extends ConsumerWidget {
  const PhotoCard(this.title, {super.key, this.note = 'No people, papers or phone numbers', required this.photo, required this.onPhoto});
  final String title, note;
  final Uint8List? photo;
  final ValueChanged<Uint8List>? onPhoto;

  @override
  Widget build(BuildContext context, WidgetRef ref) => ZCard(
        done: photo != null,
        onTap: onPhoto == null
            ? null
            : () async {
                final photo = await askForPhoto(context, ref);
                if (photo != null) onPhoto!(photo);
              },
        child: Row(spacing: 13, children: [
          Icon(photo == null ? Icons.photo_camera_outlined : Icons.check, color: AppColors.teal),
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
              Small(photo == null ? note : 'Ready to send'),
            ]),
          ),
          Text(photo == null ? 'Add' : 'Change',
              style: const TextStyle(fontWeight: FontWeight.w700, color: AppColors.teal, decoration: TextDecoration.underline)),
        ]),
      );
}

/// A photo that the other side sent, small, with a word about it.
class PhotoSeen extends StatelessWidget {
  const PhotoSeen(this.path, {super.key, required this.title, required this.text});
  final String path, title, text;

  @override
  Widget build(BuildContext context) => ZCard(
        done: true,
        child: Row(spacing: 13, children: [
          PrivatePhoto(path, size: 64, label: title),
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
              Small(text),
            ]),
          ),
        ]),
      );
}

/// A photo only some people may open. It is kept in memory while it is on the screen, and nowhere else.
final privatePhotoProvider = FutureProvider.autoDispose.family<Uint8List, String>((ref, path) async {
  final answer = await ref.read(dioClientProvider).get<List<int>>(path, options: Options(responseType: ResponseType.bytes));
  return Uint8List.fromList(answer.data!);
});

class PrivatePhoto extends ConsumerWidget {
  const PrivatePhoto(this.path, {super.key, this.size = 96, required this.label});
  final String path, label;
  final double size;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final photo = ref.watch(privatePhotoProvider(path));
    return photo.when(
      loading: () => _box(const CircularProgressIndicator(semanticsLabel: 'Loading the photo')),
      error: (_, __) => _box(IconButton(
          tooltip: 'Try again', onPressed: () => ref.invalidate(privatePhotoProvider(path)), icon: const Icon(Icons.refresh))),
      data: (bytes) => Semantics(
        button: true,
        label: '$label. Open large',
        child: InkWell(
          onTap: () => Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => _Large(bytes: bytes, label: label))),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(10),
            child: Image.memory(bytes, width: size, height: size, fit: BoxFit.cover, excludeFromSemantics: true, errorBuilder: (_, __, ___) => _box(const Icon(Icons.broken_image_outlined))),
          ),
        ),
      ),
    );
  }

  Widget _box(Widget child) => Container(
      width: size,
      height: size,
      alignment: Alignment.center,
      decoration: BoxDecoration(color: AppColors.border, borderRadius: BorderRadius.circular(10)),
      child: child);
}

class _Large extends StatelessWidget {
  const _Large({required this.bytes, required this.label});
  final Uint8List bytes;
  final String label;

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: Text(label), backgroundColor: AppColors.teal, foregroundColor: Colors.white),
        body: InteractiveViewer(maxScale: 6, child: Center(child: Image.memory(bytes, semanticLabel: label))),
      );
}
