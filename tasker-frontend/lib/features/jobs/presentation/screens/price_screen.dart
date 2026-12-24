import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../provider/presentation/provider_data.dart';
import '../../domain/models/job.dart';
import '../widgets/sending.dart';

/// The provider looked at the job and now writes the price for the labour.
class PriceScreen extends ConsumerStatefulWidget {
  const PriceScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<PriceScreen> createState() => _PriceScreenState();
}

class _PriceScreenState extends ConsumerState<PriceScreen> with Sending {
  final _price = TextEditingController(), _note = TextEditingController();
  String? _problem;

  @override
  void dispose() {
    _price.dispose();
    _note.dispose();
    super.dispose();
  }

  Future<void> _leaveWithout() async {
    final why = await askForWords(context,
        title: 'Leave without a price?',
        text: 'Our team looks at it and decides who gets the call-out fee.',
        label: 'Why not?',
        send: 'Leave without a price');
    if (why != null) await send(widget.jobId, (jobs) => jobs.leaveWithoutPrice(widget.jobId, why), done: 'We told the client. Our team decides about the call-out fee.');
  }

  @override
  Widget build(BuildContext context) => whenPossible(widget.jobId, 'Look first, then price', 'SEND_QUOTE', _page);

  Widget _page(Job job, String client) {
    final limits = job.work!.limits!;
    final (fee, most) = (job.priceKes!, limits.mostLabourKes!);
    final labour = PriceInputs.read(_price.text);
    final good = labour != null && labour >= fee && labour <= most;
    return ZPage(
      title: 'Look first, then price',
      subtitle: '${job.title}, $client in ${job.area}',
      back: 'Your job',
      onBack: () => leave(job.id),
      bottom: [
        Small('$client has ${limits.answerMinutes} minutes to answer. You can change it once.', center: true),
        MainButton(good ? 'Send ${kes(labour)} to $client' : 'Send the price to $client', busy: busy, onPressed: () {
          if (good) {
            send(job.id, (jobs) => jobs.sendPrice(job.id, labour, _note.text.trim()));
          } else {
            setState(() => _problem = 'Write a price from ${kes(fee)} to ${kes(most)}.');
          }
        }),
        if (job.steps.contains('LEAVE_WITHOUT_QUOTE')) QuietButton('I cannot give a price', onPressed: busy ? null : _leaveWithout),
      ],
      children: [
        ZField('Your price for the labour',
            controller: _price,
            keyboard: TextInputType.number,
            hint: 'KES',
            helper: 'From ${kes(fee)} to ${kes(most)}. Parts are not included.',
            error: _problem,
            onChanged: (_) => setState(() => _problem = null)),
        ZField('What will you do?', controller: _note, lines: 3, maxLength: 500),
        if (good)
          InfoCard([
            ('Already paid (call-out fee)', kes(fee)),
            ('$client still pays', kes(labour - fee)),
            // Only the call-out fee: then we keep nothing.
            ('You get', kes(labour == fee ? fee : limits.youGet(labour))),
          ]),
      ],
    );
  }
}
