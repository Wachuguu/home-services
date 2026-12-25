/// True only in the demo for friends (scripts/build-demo.sh). In the real app the compiler leaves all demo code out.
abstract final class Demo {
  static const bool on = bool.fromEnvironment('DEMO');
}
