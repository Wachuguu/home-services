/// The app's name and slogan. This is the only place to change them.
/// Afterwards run `dart run tool/apply_brand.dart`, which copies them to the files
/// that Android, iPhone, Linux and the website read before the app starts.
abstract final class Brand {
  static const String name = 'Zeidi';
  static const String slogan = 'Get more done.';
}
