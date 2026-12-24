/// Whole shillings with a comma, for example "KES 2,500".
String kes(int amount) =>
    'KES ${amount.toString().replaceAllMapped(RegExp(r'(\d)(?=(\d{3})+$)'), (match) => '${match[1]},')}';
