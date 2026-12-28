import 'dart:math';
import 'dart:typed_data';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

void main() => runApp(MaterialApp(theme: ThemeData.dark(), home: const ToneScreen()));

class ToneScreen extends StatefulWidget {
  const ToneScreen({super.key});

  @override
  State<ToneScreen> createState() => _ToneScreenState();
}

class _ToneScreenState extends State<ToneScreen> {
  static const channel = MethodChannel('concerto');
  double hz = 440;
  double seconds = 2;

  Uint8List wav(int rate) {
    final count = (rate * seconds).round();
    final data = ByteData(44 + count * 2);
    void tag(int at, String s) {
      for (var i = 0; i < s.length; i++) {
        data.setUint8(at + i, s.codeUnitAt(i));
      }
    }

    tag(0, 'RIFF');
    data.setUint32(4, 36 + count * 2, Endian.little);
    tag(8, 'WAVE');
    tag(12, 'fmt ');
    data.setUint32(16, 16, Endian.little);
    data.setUint16(20, 1, Endian.little);
    data.setUint16(22, 1, Endian.little);
    data.setUint32(24, rate, Endian.little);
    data.setUint32(28, rate * 2, Endian.little);
    data.setUint16(32, 2, Endian.little);
    data.setUint16(34, 16, Endian.little);
    tag(36, 'data');
    data.setUint32(40, count * 2, Endian.little);
    final fade = rate ~/ 100;
    for (var i = 0; i < count; i++) {
      final gain = min(1.0, min(i, count - 1 - i) / fade);
      final sample = sin(2 * pi * hz * i / rate) * gain * 16000;
      data.setInt16(44 + i * 2, sample.round(), Endian.little);
    }
    return data.buffer.asUint8List();
  }

  Future<void> send() async {
    final rate = await channel.invokeMethod<int>('rate') ?? 44100;
    await channel.invokeMethod('send', wav(rate));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Tone Generator')),
      body: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          children: [
            Text('${hz.round()} Hz'),
            Slider(value: hz, min: 50, max: 2000, onChanged: (v) => setState(() => hz = v)),
            Text('${seconds.toStringAsFixed(1)} s'),
            Slider(value: seconds, min: 0.5, max: 10, onChanged: (v) => setState(() => seconds = v)),
            FilledButton(onPressed: send, child: const Text('Add to Concerto')),
          ],
        ),
      ),
    );
  }
}
