part of 'paper.dart';

// Original vector geometry from paper.js and the approved directory mascot.
enum PaperGlyph {
  home,
  office,
  book,
  map,
  user,
  plus,
  arrow,
  search,
  tick,
  clock,
  star,
  alert,
  close,
  folder,
  edit,
  panda,
}

class PaperIcon extends StatelessWidget {
  const PaperIcon(this.glyph, {super.key, this.active = false, this.size = 22});
  final PaperGlyph glyph;
  final bool active;
  final double size;
  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: CustomPaint(
      size: Size(size, glyph == PaperGlyph.panda ? size * 78 / 112 : size),
      painter: _Art(glyph, active),
    ),
  );
}

class _Art extends CustomPainter {
  const _Art(this.glyph, this.active);
  final PaperGlyph glyph;
  final bool active;
  @override
  bool shouldRepaint(_Art old) => old.glyph != glyph || old.active != active;
  @override
  void paint(Canvas c, Size size) {
    void draw(Path p, Color? fill, Color line, double w) {
      if (fill != null) c.drawPath(p, Paint()..color = fill);
      c.drawPath(
        p,
        Paint()
          ..color = line
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round
          ..strokeWidth = w,
      );
    }

    c.save();
    if (glyph == PaperGlyph.panda) {
      c.scale(size.width / 112);
      draw(
        Path()
          ..moveTo(4, 41)
          ..lineTo(11, 44)
          ..moveTo(9, 31)
          ..lineTo(14, 37)
          ..moveTo(99, 19)
          ..lineTo(101, 25)
          ..lineTo(107, 27)
          ..lineTo(101, 29)
          ..lineTo(99, 35)
          ..lineTo(97, 29)
          ..lineTo(91, 27)
          ..lineTo(97, 25)
          ..lineTo(99, 19)
          ..close(),
        const Color(0xffffda35),
        const Color(0xff392e25),
        2.3,
      );
      c.save();
      c.translate(60.0, 44.0);
      c.rotate(0.12217304763960307);
      c.translate(-60.0, -44.0);
      draw(
        Path()..addOval(
          Rect.fromCenter(
            center: const Offset(35, 20),
            width: 20.0,
            height: 20.0,
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()..addOval(
          Rect.fromCenter(
            center: const Offset(76, 18),
            width: 20.0,
            height: 20.0,
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()
          ..moveTo(26, 38)
          ..cubicTo(26, 6, 80, 0, 86, 35)
          ..quadraticBezierTo(90, 58, 57, 58)
          ..quadraticBezierTo(24, 58, 26, 38)
          ..close(),
        Colors.white,
        const Color(0xff392e25),
        2.3,
      );
      c.save();
      c.translate(42.0, 33.0);
      c.rotate(0.5235987755982988);
      c.translate(-42.0, -33.0);
      draw(
        Path()..addOval(
          Rect.fromCenter(
            center: const Offset(42, 33),
            width: 12.0,
            height: 16.0,
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      c.restore();
      c.save();
      c.translate(69.0, 32.0);
      c.rotate(-0.5235987755982988);
      c.translate(-69.0, -32.0);
      draw(
        Path()..addOval(
          Rect.fromCenter(
            center: const Offset(69, 32),
            width: 12.0,
            height: 16.0,
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      c.restore();
      draw(
        Path()
          ..moveTo(54, 37)
          ..lineTo(58, 37)
          ..lineTo(56, 39)
          ..lineTo(54, 37)
          ..close()
          ..moveTo(51, 41)
          ..quadraticBezierTo(56, 46, 61, 41),
        null,
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()
          ..moveTo(43, 31)
          ..lineTo(43, 32)
          ..moveTo(67, 30)
          ..lineTo(67, 31),
        const Color(0xff392e25),
        Colors.white,
        2.3,
      );
      draw(
        Path()
          ..moveTo(35, 42)
          ..lineTo(39, 42)
          ..moveTo(73, 41)
          ..lineTo(77, 41),
        const Color(0xff392e25),
        const Color(0xffffa78c),
        4,
      );
      c.restore();
      c.save();
      c.translate(55.0, 56.0);
      c.rotate(-0.10471975511965978);
      c.translate(-55.0, -56.0);
      draw(
        Path()
          ..moveTo(19, 47)
          ..quadraticBezierTo(19, 43, 23, 43)
          ..lineTo(43, 43)
          ..lineTo(49, 49)
          ..lineTo(87, 49)
          ..quadraticBezierTo(92, 49, 91, 54)
          ..lineTo(88, 69)
          ..lineTo(24, 69)
          ..lineTo(19, 47)
          ..close(),
        const Color(0xffffdc44),
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()
          ..moveTo(51, 58)
          ..lineTo(67, 58),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()..addRRect(
          RRect.fromRectAndRadius(
            const Rect.fromLTWH(29, 43, 12, 10),
            const Radius.circular(5),
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      draw(
        Path()..addRRect(
          RRect.fromRectAndRadius(
            const Rect.fromLTWH(72, 44, 12, 10),
            const Radius.circular(5),
          ),
        ),
        const Color(0xff392e25),
        const Color(0xff392e25),
        2.3,
      );
      c.restore();
    } else {
      c.scale(size.width / 24);
      final p = switch (glyph) {
        PaperGlyph.home =>
          (Path()
            ..moveTo(3, 11)
            ..lineTo(12, 3)
            ..lineTo(21, 11)
            ..lineTo(21, 20)
            ..quadraticBezierTo(21, 21, 19, 21)
            ..lineTo(14, 21)
            ..lineTo(14, 14)
            ..lineTo(10, 14)
            ..lineTo(10, 21)
            ..lineTo(5, 21)
            ..quadraticBezierTo(3, 21, 3, 19)
            ..lineTo(3, 11)
            ..close()),
        PaperGlyph.office =>
          (Path()
            ..moveTo(4, 21)
            ..lineTo(4, 5)
            ..lineTo(14, 3)
            ..lineTo(14, 21)
            ..moveTo(14, 10)
            ..lineTo(20, 10)
            ..lineTo(20, 21)
            ..moveTo(2, 21)
            ..lineTo(22, 21)
            ..moveTo(8, 8)
            ..lineTo(10, 8)
            ..moveTo(8, 12)
            ..lineTo(10, 12)
            ..moveTo(8, 16)
            ..lineTo(10, 16)),
        PaperGlyph.book =>
          (Path()
            ..moveTo(6, 3)
            ..lineTo(19, 3)
            ..quadraticBezierTo(20, 3, 20, 5)
            ..lineTo(20, 21)
            ..lineTo(6, 21)
            ..quadraticBezierTo(4, 21, 4, 19)
            ..lineTo(4, 5)
            ..quadraticBezierTo(4, 3, 6, 3)
            ..close()
            ..moveTo(8, 4)
            ..lineTo(8, 20)
            ..moveTo(11, 8)
            ..lineTo(17, 8)
            ..moveTo(11, 12)
            ..lineTo(15, 12)),
        PaperGlyph.map =>
          (Path()
            ..moveTo(2, 6)
            ..lineTo(9, 3)
            ..lineTo(15, 6)
            ..lineTo(22, 3)
            ..lineTo(22, 18)
            ..lineTo(15, 21)
            ..lineTo(9, 18)
            ..lineTo(2, 21)
            ..lineTo(2, 6)
            ..close()
            ..moveTo(9, 3)
            ..lineTo(9, 18)
            ..moveTo(15, 6)
            ..lineTo(15, 21)),
        PaperGlyph.user =>
          (Path()
            ..moveTo(7, 8)
            ..cubicTo(7, 10.76142, 9.238576, 13, 12, 13)
            ..cubicTo(14.76142, 13, 17, 10.76142, 17, 8)
            ..cubicTo(17, 5.238576, 14.76142, 3, 12, 3)
            ..cubicTo(9.238576, 3, 7, 5.238576, 7, 8)
            ..close()
            ..moveTo(3, 21)
            ..quadraticBezierTo(3, 15, 12, 15)
            ..quadraticBezierTo(21, 15, 21, 21)
            ..lineTo(3, 21)
            ..close()),
        PaperGlyph.plus =>
          (Path()
            ..moveTo(4, 12)
            ..lineTo(20, 12)
            ..moveTo(12, 4)
            ..lineTo(12, 20)),
        PaperGlyph.arrow =>
          (Path()
            ..moveTo(9, 5)
            ..lineTo(16, 12)
            ..lineTo(9, 19)),
        PaperGlyph.search =>
          (Path()
            ..moveTo(17, 10)
            ..cubicTo(17, 13.86599, 13.86599, 17, 10, 17)
            ..cubicTo(6.134007, 17, 3, 13.86599, 3, 10)
            ..cubicTo(3, 6.134007, 6.134007, 3, 10, 3)
            ..cubicTo(13.86599, 3, 17, 6.134007, 17, 10)
            ..close()
            ..moveTo(15, 15)
            ..lineTo(21, 21)),
        PaperGlyph.tick =>
          (Path()
            ..moveTo(4, 12)
            ..lineTo(9, 17)
            ..lineTo(20, 6)),
        PaperGlyph.clock =>
          (Path()
            ..moveTo(3, 12)
            ..cubicTo(3, 7.029437, 7.029437, 3, 12, 3)
            ..cubicTo(16.97056, 3, 21, 7.029437, 21, 12)
            ..cubicTo(21, 16.97056, 16.97056, 21, 12, 21)
            ..cubicTo(7.029437, 21, 3, 16.97056, 3, 12)
            ..moveTo(12, 6)
            ..lineTo(12, 12)
            ..lineTo(16, 14)),
        PaperGlyph.star =>
          (Path()
            ..moveTo(12, 2)
            ..lineTo(15, 8)
            ..lineTo(22, 9)
            ..lineTo(17, 14)
            ..lineTo(18, 21)
            ..lineTo(12, 18)
            ..lineTo(6, 21)
            ..lineTo(7, 14)
            ..lineTo(2, 9)
            ..lineTo(9, 8)
            ..lineTo(12, 2)
            ..close()),
        PaperGlyph.alert =>
          (Path()
            ..moveTo(12, 3)
            ..lineTo(2, 21)
            ..lineTo(22, 21)
            ..lineTo(12, 3)
            ..close()
            ..moveTo(12, 10)
            ..lineTo(12, 14)
            ..moveTo(12, 17)
            ..lineTo(12, 17.2)),
        PaperGlyph.close =>
          (Path()
            ..moveTo(5, 5)
            ..lineTo(19, 19)
            ..moveTo(19, 5)
            ..lineTo(5, 19)),
        PaperGlyph.folder =>
          (Path()
            ..moveTo(2, 6)
            ..quadraticBezierTo(2, 4, 4, 4)
            ..lineTo(10, 4)
            ..lineTo(13, 7)
            ..lineTo(20, 7)
            ..quadraticBezierTo(22, 7, 22, 9)
            ..lineTo(22, 19)
            ..lineTo(2, 19)
            ..lineTo(2, 6)
            ..close()
            ..moveTo(3, 11)
            ..lineTo(21, 11)),
        PaperGlyph.edit =>
          (Path()
            ..moveTo(4, 16)
            ..lineTo(16, 4)
            ..quadraticBezierTo(18, 2, 20, 4)
            ..quadraticBezierTo(22, 6, 20, 8)
            ..lineTo(8, 20)
            ..lineTo(3, 21)
            ..lineTo(4, 16)
            ..close()
            ..moveTo(14, 6)
            ..lineTo(18, 10)),
        PaperGlyph.panda => Path(),
      };
      draw(p, active ? PaperTokens.gold : null, PaperTokens.ink, 1.85);
    }
    c.restore();
  }
}
