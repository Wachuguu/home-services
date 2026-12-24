import 'dart:convert';
import 'dart:math';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:geolocator/geolocator.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/data/datasources/auth_remote_ds.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../auth/presentation/widgets/code_page.dart';
import '../../../categories/domain/models/service_category.dart';
import '../../../categories/presentation/controllers/category_controller.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/booking_parts.dart';

/// The client describes the job (BOOK-01). What is asked depends on the service: a size, hours, or its own questions.
class CreateJobScreen extends ConsumerStatefulWidget {
  final String categoryId;
  const CreateJobScreen({super.key, required this.categoryId});

  @override
  ConsumerState<CreateJobScreen> createState() => _CreateJobScreenState();
}

class _CreateJobScreenState extends ConsumerState<CreateJobScreen> {
  final _form = GlobalKey<FormState>();
  final _estate = TextEditingController();
  final _landmark = TextEditingController();
  final _details = TextEditingController();
  final Map<int, String> _answers = {};
  final Map<int, TextEditingController> _texts = {};
  int? _size;
  int _hours = 3;
  DateTime? _startsAt;
  bool _busy = false;
  final List<Uint8List> _photos = [];

  /// Null while we are still asking the phone. A failed or refused location is never replaced by an invented one.
  bool? _hasPlace;
  double? _latitude, _longitude;
  List<({int id, String name})> _areas = [];
  int? _area;

  /// The key belongs to exactly this request. If the same request is sent again, the server gives the first job back.
  String _key = '';
  String _sent = '';

  @override
  void initState() {
    super.initState();
    _findPlace();
  }

  @override
  void dispose() {
    _estate.dispose();
    _landmark.dispose();
    _details.dispose();
    for (final text in _texts.values) {
      text.dispose();
    }
    super.dispose();
  }

  Future<void> _findPlace() async {
    try {
      var allowed = await Geolocator.checkPermission();
      if (allowed == LocationPermission.denied) allowed = await Geolocator.requestPermission();
      if (allowed != LocationPermission.always && allowed != LocationPermission.whileInUse) throw 'not allowed';
      final place = await Geolocator.getCurrentPosition(
          locationSettings: const LocationSettings(accuracy: LocationAccuracy.high, timeLimit: Duration(seconds: 15)));
      if (!mounted || _hasPlace != null) return; // an area was chosen in the meantime
      setState(() {
        _latitude = place.latitude;
        _longitude = place.longitude;
        _hasPlace = true;
      });
    } catch (_) {
      if (mounted && _hasPlace == null) await _useArea();
    }
  }

  /// Without a location, or when booking for another place, the client picks an area we serve.
  Future<void> _useArea() async {
    setState(() {
      _latitude = _longitude = null;
      _hasPlace = false;
    });
    try {
      final areas = await ref.read(jobRemoteDsProvider).areas();
      if (!mounted) return;
      setState(() {
        _areas = areas;
        if (areas.length == 1) _area = areas.single.id;
      });
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    }
  }

  Future<void> _pickTime() async {
    final time = await askForTime(context);
    if (time != null && mounted) setState(() => _startsAt = time);
  }

  Future<void> _addPhoto() async {
    final photo = await askForPhoto(context, ref);
    if (photo != null && mounted) setState(() => _photos.add(photo));
  }

  Future<void> _send(ServiceCategory service) async {
    if (!formIsReady(_form)) return;
    final missing = service.pricingType == 'FIXED' && _size == null
        ? 'Choose the size of your home.'
        : _startsAt == null
            ? 'Choose a day and time.'
            : service.questions.any((q) => (_answers[q.id] ?? '').trim().isEmpty)
                ? 'Please answer every question.'
            : _latitude == null && _area == null
                ? 'Choose your area.'
                : null;
    if (missing != null) return showMessage(context, missing);

    setState(() => _busy = true);
    try {
      final job = await _request({
        'serviceId': int.parse(service.id),
        if (service.pricingType == 'FIXED') 'sizeId': _size,
        if (service.pricingType == 'HOURLY') 'hours': _hours,
        if (_latitude != null) ...{'latitude': _latitude, 'longitude': _longitude} else 'areaId': _area,
        'estate': _estate.text.trim(),
        'landmark': _landmark.text.trim(),
        'description': _details.text.trim(),
        'startsAt': _startsAt!.toIso8601String(),
        'answers': [for (final a in _answers.entries) {'questionId': a.key, 'answer': a.value}],
      });
      var lost = 0;
      for (final photo in _photos) {
        try {
          await ref.read(jobRemoteDsProvider).addPhoto(job.id, photo);
        } on ApiError {
          lost++; // the request itself is safe, so go on
        }
      }
      ref.invalidate(myJobsProvider);
      if (lost > 0 && mounted) showMessage(context, 'Your request is saved, but a photo did not arrive. Add it again under My jobs.');
      if (mounted) context.pushReplacement('/jobs/${job.id}/providers');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The first booking needs a verified phone number. After the code, the booking goes on by itself.
  Future<Job> _request(Map<String, dynamic> body) async {
    final text = jsonEncode(body);
    if (text != _sent) {
      _sent = text;
      _key = [for (var i = 0; i < 16; i++) Random.secure().nextInt(256).toRadixString(16).padLeft(2, '0')].join();
    }
    final jobs = ref.read(jobRemoteDsProvider);
    try {
      return await jobs.request(body, _key);
    } on ApiError catch (e) {
      if (e.code != 'PHONE_NOT_VERIFIED') rethrow;
      final server = ref.read(authRemoteDsProvider);
      try {
        await server.sendPhoneCode();
      } catch (e) {
        throw ApiError.from(e);
      }
      final verified = mounted &&
          await askForCode(context,
              subtitle: 'We sent 6 numbers to ${localPhone(ref.read(authControllerProvider).valueOrNull?.phoneNumber ?? 'your phone')}',
              why: 'This stops people from sending a cleaner to a home where nobody asked for one. You do it only once.',
              button: 'Continue to my booking',
              onCode: server.verifyPhone,
              onSendAgain: server.sendPhoneCode);
      if (!verified) throw const ApiError('Enter the SMS code to finish your booking.');
      return jobs.request(body, _key);
    }
  }

  @override
  Widget build(BuildContext context) {
    final services = ref.watch(categoryControllerProvider);
    final service = services.valueOrNull?.where((s) => s.id == widget.categoryId).firstOrNull;
    if (service != null) return Scaffold(body: Form(key: _form, child: _formFor(service)));
    return Scaffold(
      body: services.hasValue
          ? const ZPage(title: 'Not open now', back: 'Home', children: [Text('We do not offer this service right now.')])
          : ZWaiting(title: 'Book a service', back: 'Home', error: services.error, onRetry: () => ref.invalidate(categoryControllerProvider)),
    );
  }

  Widget _formFor(ServiceCategory service) {
    return ZPage(
      title: service.name,
      subtitle: 'Tell us about the job',
      back: 'Home',
      bottom: [MainButton('See who can come', busy: _busy, onPressed: () => _send(service))],
      children: [
        if (service.pricingType == 'FIXED') ...[
          const Section('How big is it?'),
          Choices(
              all: {for (final size in service.sizes) size.id: size.name}, chosen: _size, onChoose: (size) => setState(() => _size = size)),
        ],
        if (service.pricingType == 'HOURLY') ...[
          const Section('How many hours?'),
          Choices(all: {for (var h = 2; h <= 8; h++) h: '$h'}, chosen: _hours, onChoose: (hours) => setState(() => _hours = hours)),
          const Small('A bedsitter takes about 2 hours, and each bedroom about 1 more.'),
        ],
        for (final question in service.questions) ..._question(question),
        const Section('When?'),
        TimeCard(time: _startsAt, onTap: _pickTime),
        const Section('Where?'),
        ..._place(),
        ZField('Estate',
            controller: _estate,
            hint: 'For example Olekasasi',
            maxLength: 120,
            validator: (text) => text!.trim().isEmpty ? 'Write your estate.' : null),
        ZField('Landmark',
            controller: _landmark,
            hint: 'For example blue gate near Total',
            helper: 'The provider sees your estate and landmark only after you have paid.',
            maxLength: 200,
            validator: (text) => text!.trim().isEmpty ? 'Write a landmark, so the provider finds you.' : null),
        ZField('Anything else? (optional)', controller: _details, lines: 3, maxLength: 1000, helper: 'Please leave out phone numbers.'),
        const Section('Photos (optional)'),
        PhotoRow(
          photos: [for (final photo in _photos) Image.memory(photo, width: 96, height: 96, fit: BoxFit.cover, semanticLabel: 'Your photo')],
          onAdd: _photos.length < 5 ? _addPhoto : null,
          onRemove: (i) => setState(() => _photos.removeAt(i)),
        ),
      ],
    );
  }

  List<Widget> _place() => switch (_hasPlace) {
        null => [
            const Text('Finding where you are...'),
            _left(QuietButton('Choose an area instead', onPressed: _useArea)),
          ],
        true => [
            const Text('We use the place where you are now.'),
            _left(QuietButton('The job is somewhere else', onPressed: _useArea)),
          ],
        false => [
            Choices(all: {for (final area in _areas) area.id: area.name}, chosen: _area, onChoose: (area) => setState(() => _area = area)),
          ],
      };

  static Widget _left(Widget child) => Align(alignment: Alignment.centerLeft, child: child);

  List<Widget> _question(ServiceQuestion question) => question.choices.isEmpty
      ? [
          ZField(question.text,
              controller: _texts.putIfAbsent(question.id, TextEditingController.new),
              maxLength: 300,
              onChanged: (answer) => _answers[question.id] = answer,
              validator: (answer) => answer!.trim().isEmpty ? 'Please answer this.' : null)
        ]
      : [
          Section(question.text),
          Choices(
              all: {for (final choice in question.choices) choice: choice},
              chosen: _answers[question.id],
              onChoose: (answer) => setState(() => _answers[question.id] = answer)),
        ];
}
