"""Session summary window — Windows counterpart of Android ``ui/SummaryDialog.kt``.

Shows ride statistics of one saved session; clicking a value row expands a
time-curve chart with value/time axes and a distribution line (min/Q1/median/
Q3/max/mean). All math lives in ``core/ride_summary.py``.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

from PySide6.QtCore import QPointF, QRectF, Qt
from PySide6.QtGui import QColor, QPainter, QPainterPath, QPen
from PySide6.QtWidgets import (
    QDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QVBoxLayout,
    QWidget,
)

from ..core import ride_summary as rs
from ..i18n import tr

COLORS = {
    "speed": "#0a84ff",
    "rpm": "#ff453a",
    "fuel": "#30d158",
    "tps": "#ff9f0a",
    "accel": "#bf5af2",
}


class MetricChartWidget(QWidget):
    """Time curve + axes + distribution line for one summary metric."""

    def __init__(self, label: str, spread, unit: str, decimals: int,
                 color: str, values: list, duration_sec: float, parent=None):
        super().__init__(parent)
        self.label = label
        self.spread = spread
        self.unit = unit
        self.decimals = decimals
        self.color = QColor(color)
        self.values = list(values or [])
        self.duration_sec = float(duration_sec or 0.0)
        self.axis = rs.nice_axis(spread.min, spread.max)
        self.curve = rs.decimate(self.values, rs.MAX_POINTS)
        self.time_ticks = rs.time_ticks(self.duration_sec)
        self.segments: list[list[QPointF]] = []
        self.setMinimumHeight(218)
        # grows with the window (maximised / full screen)
        self.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)

    def sizeHint(self):
        from PySide6.QtCore import QSize
        return QSize(460, 218)

    # -- painting -----------------------------------------------------------
    def paintEvent(self, event) -> None:  # noqa: N802 - Qt API
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        w, h = self.width(), self.height()
        # panel background
        p.setPen(Qt.NoPen)
        p.setBrush(QColor(127, 127, 127, 38))
        p.drawRoundedRect(QRectF(0, 0, w, h), 8, 8)

        f = self.font()
        f.setPointSizeF(max(7.5, f.pointSizeF() - 1.0))
        p.setFont(f)
        # header: label (unit) on the left, median in the metric colour on the right
        title = f"{self.label} ({self.unit})" if self.unit else self.label
        fh = f
        fh.setBold(True)
        p.setFont(fh)
        p.setPen(QColor(160, 160, 160))
        p.drawText(QRectF(10, 4, w - 140, 18), Qt.AlignLeft | Qt.AlignVCenter, title)
        p.setPen(self.color)
        p.drawText(QRectF(w - 140, 4, 130, 18), Qt.AlignRight | Qt.AlignVCenter,
                   rs.format_metric_value(self.spread.median, self.decimals, self.unit))
        p.setFont(f)

        left, right, top = 46.0, max(60.0, w - 12.0), 28.0
        axis_y = h - 40.0
        stats_y = h - 12.0
        plot_w = max(1.0, right - left)
        plot_h = max(1.0, axis_y - top)
        axis = self.axis
        span = axis.max - axis.min

        def y_of(v: float) -> float:
            if span <= 0.0:
                return top + plot_h / 2.0
            t = min(1.0, max(0.0, (float(v) - axis.min) / span))
            return axis_y - plot_h * t

        n = len(self.values)

        def x_of(index: int) -> float:
            if n <= 1:
                return left
            return left + plot_w * (float(index) / float(n - 1))

        grid = QColor(127, 127, 127, 90)
        axis_col = QColor(150, 150, 150)
        text_col = QColor(160, 160, 160)

        # horizontal grid + value ticks
        for t in axis.ticks:
            ty = y_of(t)
            p.setPen(QPen(grid, 1))
            p.drawLine(QPointF(left, ty), QPointF(right, ty))
            p.setPen(QPen(axis_col, 1.5))
            p.drawLine(QPointF(left - 3, ty), QPointF(left, ty))
            p.setPen(text_col)
            p.drawText(QRectF(0, ty - 8, left - 6, 16),
                       Qt.AlignRight | Qt.AlignVCenter,
                       rs.format_tick(t, axis.decimals))

        # vertical grid + time ticks
        dur = self.duration_sec if self.duration_sec > 0 else 0.0
        if dur > 0:
            for t in self.time_ticks:
                tx = left + plot_w * min(1.0, max(0.0, t / dur))
                if t > 0:
                    p.setPen(QPen(grid, 1))
                    p.drawLine(QPointF(tx, top), QPointF(tx, axis_y))
                p.setPen(QPen(axis_col, 1.5))
                p.drawLine(QPointF(tx, axis_y), QPointF(tx, axis_y + 3))
                p.setPen(text_col)
                lx = min(max(tx, 18.0), w - 18.0)
                p.drawText(QRectF(lx - 24, axis_y + 4, 48, 14),
                           Qt.AlignHCenter | Qt.AlignTop,
                           rs.format_ride_duration(t))

        # axes
        p.setPen(QPen(axis_col, 1.5))
        p.drawLine(QPointF(left, top), QPointF(left, axis_y))
        p.drawLine(QPointF(left, axis_y), QPointF(right, axis_y))

        # curve segments (gaps start a new segment)
        segments: list[list[QPointF]] = []
        cur: list[QPointF] = []
        for pt in self.curve:
            if pt.break_before and cur:
                segments.append(cur)
                cur = []
            cur.append(QPointF(x_of(pt.index), y_of(pt.value)))
        if cur:
            segments.append(cur)
        self.segments = segments

        stroke = QPen(self.color, 2.0)
        stroke.setCapStyle(Qt.RoundCap)
        stroke.setJoinStyle(Qt.RoundJoin)
        fill = QColor(self.color)
        fill.setAlpha(36)
        for seg in segments:
            if len(seg) == 1:
                p.setPen(Qt.NoPen)
                p.setBrush(self.color)
                p.drawEllipse(seg[0], 2.2, 2.2)
                continue
            area = QPainterPath()
            area.moveTo(seg[0].x(), axis_y)
            for pt in seg:
                area.lineTo(pt)
            area.lineTo(seg[-1].x(), axis_y)
            area.closeSubpath()
            p.setPen(Qt.NoPen)
            p.setBrush(fill)
            p.drawPath(area)
            line = QPainterPath()
            line.moveTo(seg[0])
            for pt in seg[1:]:
                line.lineTo(pt)
            p.setPen(stroke)
            p.setBrush(Qt.NoBrush)
            p.drawPath(line)

        # distribution line
        p.setPen(text_col)
        p.drawText(
            QRectF(8, stats_y - 16, w - 16, 16),
            Qt.AlignLeft | Qt.AlignVCenter,
            tr(
                "summary.spread_line",
                min=rs.format_metric_value(self.spread.min, self.decimals),
                q1=rs.format_metric_value(self.spread.q1, self.decimals),
                med=rs.format_metric_value(self.spread.median, self.decimals),
                q3=rs.format_metric_value(self.spread.q3, self.decimals),
                max=rs.format_metric_value(self.spread.max, self.decimals),
                avg=rs.format_metric_value(self.spread.avg, self.decimals),
            ),
        )
        p.end()


class SummaryRow(QFrame):
    """One summary line; clickable rows carry a ▸/▾ marker and toggle a chart."""

    def __init__(self, label: str, value: str, on_click=None, parent=None):
        super().__init__(parent)
        self._on_click = on_click
        self._label_text = label
        self._clickable = on_click is not None
        self._expanded = False
        self.setFrameShape(QFrame.NoFrame)
        row = QHBoxLayout(self)
        row.setContentsMargins(8, 4, 8, 4)
        self.name_label = QLabel(label)
        self.value_label = QLabel(value)
        vf = self.value_label.font()
        vf.setBold(True)
        self.value_label.setFont(vf)
        row.addWidget(self.name_label, 1)
        row.addWidget(self.value_label)
        if self._clickable:
            self.setCursor(Qt.PointingHandCursor)
            self._apply_style()

    def set_expanded(self, expanded: bool) -> None:
        self._expanded = bool(expanded) and self._clickable
        if self._clickable:
            self._apply_style()

    def _apply_style(self) -> None:
        prefix = "▾ " if self._expanded else "▸ "
        self.name_label.setText(prefix + self._label_text)
        f = self.name_label.font()
        f.setBold(self._clickable)
        self.name_label.setFont(f)
        if self._clickable:
            self.name_label.setStyleSheet("color: #2f7fd6;")
            self.setStyleSheet(
                "SummaryRow { background-color: %s; border-radius: 6px; }"
                % ("rgba(47,127,214,36)" if self._expanded else "transparent")
            )
        else:
            self.name_label.setStyleSheet("color: gray;")

    def mouseReleaseEvent(self, event) -> None:  # noqa: N802 - Qt API
        if self._clickable and event.button() == Qt.LeftButton:
            self._on_click()
        super().mouseReleaseEvent(event)


class SummaryDialog(QDialog):
    def __init__(self, meta: dict, samples: list[dict], summary=None, parent=None):
        super().__init__(parent)
        self._meta = dict(meta or {})
        self._samples = list(samples or [])
        self.summary = summary if summary is not None else rs.compute(self._samples)
        self.setWindowTitle(tr("summary.title", id=self._meta.get("id", "?")))
        # normal top-level window: resizable, with minimise / maximise / close
        # buttons (double-click on the title bar maximises, drag edges resizes)
        self.setWindowFlags(
            Qt.Window
            | Qt.WindowTitleHint
            | Qt.WindowSystemMenuHint
            | Qt.WindowMinimizeButtonHint
            | Qt.WindowMaximizeButtonHint
            | Qt.WindowCloseButtonHint
        )
        self.setSizeGripEnabled(True)
        self.setMinimumSize(540, 420)
        self.resize(760, 660)

        outer = QVBoxLayout(self)
        header = QHBoxLayout()
        title = QLabel(tr("summary.title", id=self._meta.get("id", "?")))
        tf = title.font()
        tf.setBold(True)
        tf.setPointSizeF(tf.pointSizeF() + 2.0)
        title.setFont(tf)
        header.addWidget(title, 1)
        self.fullscreen_btn = QPushButton(tr("summary.fullscreen_btn"))
        self.fullscreen_btn.setToolTip(tr("summary.fullscreen_tip"))
        self.fullscreen_btn.clicked.connect(self._toggle_fullscreen)
        header.addWidget(self.fullscreen_btn)
        close_btn = QPushButton(tr("summary.close"))
        close_btn.clicked.connect(self.accept)
        header.addWidget(close_btn)
        outer.addLayout(header)

        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setFrameShape(QFrame.NoFrame)
        body = QWidget()
        self.body_layout = QVBoxLayout(body)
        self.body_layout.setContentsMargins(14, 8, 14, 12)
        self.body_layout.setSpacing(4)
        self.scroll.setWidget(body)
        outer.addWidget(self.scroll, 1)

        s = self.summary
        label = (self._meta.get("label") or "").strip() or tr("summary.session_word")
        ended = self._meta.get("ended") or tr("summary.ongoing")
        meta_line = QLabel(tr(
            "summary.meta_line", label=label,
            started=self._meta.get("started") or "-", ended=ended,
        ))
        meta_line.setStyleSheet("color: gray;")
        self.body_layout.addWidget(meta_line)

        self._groups: dict[str, tuple[QVBoxLayout, object]] = {}
        self._group_boxes: dict[str, QWidget] = {}
        self._rows: dict[str, list[SummaryRow]] = {}
        self._open_key: str | None = None
        self._charts: list[MetricChartWidget] = []
        self._bottom_stretch = -1

        if s.sample_count == 0:
            self.body_layout.addWidget(QLabel(tr("summary.no_samples")))
            self.body_layout.addStretch(1)
            return

        hint = QLabel(tr("summary.hint"))
        hint.setStyleSheet("color: gray;")
        self.body_layout.addWidget(hint)

        duration = s.duration_sec
        if len(self._samples) >= 2:
            first = rs._num(self._samples[0].get("ts"))
            last = rs._num(self._samples[-1].get("ts"))
            if last > first:
                duration = last - first
        self.duration_sec = duration
        rpm_unit = tr("summary.unit_rpm")
        kmh = tr("summary.unit_kmh")
        use_l100 = s.median_fuel_l100 is not None
        fuel_unit = tr("summary.unit_l100") if use_l100 else tr("summary.unit_lh")

        def fmt_fuel(avg: bool) -> str:
            if avg:
                if s.avg_fuel_l100 is not None:
                    return f"{s.avg_fuel_l100:.1f} {tr('summary.unit_l100')}"
                return f"{s.avg_fuel_lh:.1f} {tr('summary.unit_lh')}"
            if s.max_fuel_l100 is not None:
                return f"{s.max_fuel_l100:.1f} {tr('summary.unit_l100')}"
            return f"{s.max_fuel_lh:.1f} {tr('summary.unit_lh')}"

        def group(key: str, factory, rows: list[tuple[str, str]]) -> None:
            box = QWidget()
            lay = QVBoxLayout(box)
            lay.setContentsMargins(0, 0, 0, 0)
            lay.setSpacing(2)
            self._groups[key] = (lay, factory)
            self._group_boxes[key] = box
            self._rows[key] = []
            for row_label, row_value in rows:
                row = SummaryRow(row_label, row_value,
                                 on_click=(lambda k=key: self.toggle(k)))
                lay.addWidget(row)
                self._rows[key].append(row)
            self.body_layout.addWidget(box)

        charts = s.charts
        group("speed", lambda: MetricChartWidget(
            tr("summary.chart_speed"), charts.speed_kmh, kmh, 1, COLORS["speed"],
            rs.curve_speed(self._samples), duration, self,
        ), [
            (tr("summary.avg_speed"), f"{s.avg_speed_kmh:.1f} {kmh}"),
            (tr("summary.max_speed"), f"{s.max_speed_kmh} {kmh}"),
        ])
        group("rpm", lambda: MetricChartWidget(
            tr("summary.chart_rpm"), charts.rpm, rpm_unit, 0, COLORS["rpm"],
            rs.curve_rpm(self._samples), duration, self,
        ), [
            (tr("summary.avg_rpm"), f"{s.avg_rpm:.0f} {rpm_unit}"),
            (tr("summary.max_rpm"), f"{s.max_rpm} {rpm_unit}"),
        ])
        group("fuel", lambda: MetricChartWidget(
            tr("summary.chart_fuel"), charts.fuel, fuel_unit, 1, COLORS["fuel"],
            rs.curve_fuel(self._samples, use_l100), duration, self,
        ), [
            (tr("summary.avg_fuel"), fmt_fuel(True)),
            (tr("summary.max_fuel"), fmt_fuel(False)),
        ])
        group("tps", lambda: MetricChartWidget(
            tr("summary.chart_tps"), charts.tps, "%", 1, COLORS["tps"],
            rs.curve_tps(self._samples), duration, self,
        ), [
            (tr("summary.avg_tps"), f"{s.avg_tps:.1f} %"),
            (tr("summary.max_tps"), f"{s.max_tps:.1f} %"),
        ])
        self.body_layout.addWidget(SummaryRow(
            tr("summary.distance"), f"{s.distance_km:.2f} {tr('summary.unit_km')}",
        ))
        self.body_layout.addWidget(SummaryRow(
            tr("summary.duration"), rs.format_ride_duration(s.duration_sec),
        ))
        group("accel", lambda: MetricChartWidget(
            tr("summary.chart_accel"), charts.accel_ms2, tr("summary.unit_ms2"), 2,
            COLORS["accel"], rs.curve_accel(self._samples), duration, self,
        ), [
            (tr("summary.max_accel"), f"{s.max_accel_ms2:.2f} {tr('summary.unit_ms2')}"),
        ])
        self.body_layout.addStretch(1)
        self._bottom_stretch = self.body_layout.count() - 1

    # -- window size --------------------------------------------------------
    def _toggle_fullscreen(self) -> None:
        """Switch between a normal resizable window and full screen."""
        if self.isFullScreen():
            self.showNormal()
            self.fullscreen_btn.setText(tr("summary.fullscreen_btn"))
        else:
            self.showFullScreen()
            self.fullscreen_btn.setText(tr("summary.restore_btn"))

    def keyPressEvent(self, event) -> None:  # noqa: N802 - Qt API
        if event.key() == Qt.Key_F11:
            self._toggle_fullscreen()
            return
        if event.key() == Qt.Key_Escape and self.isFullScreen():
            self._toggle_fullscreen()
            return
        super().keyPressEvent(event)

    # -- chart toggling -----------------------------------------------------
    def toggle(self, key: str) -> None:
        """Open the chart for ``key``; clicking the open key again closes it."""
        for chart in self._charts:
            chart.setParent(None)
            chart.deleteLater()
        self._charts = []
        for box in self._group_boxes.values():
            box.setSizePolicy(QSizePolicy.Preferred, QSizePolicy.Preferred)
        if self._open_key == key:
            self._open_key = None
        else:
            self._open_key = key
            layout, factory = self._groups[key]
            chart = factory()
            layout.addWidget(chart, 1)
            self._charts.append(chart)
            # let the open chart take the extra height of a larger window
            self._group_boxes[key].setSizePolicy(
                QSizePolicy.Preferred, QSizePolicy.Expanding
            )
        if self._bottom_stretch >= 0:
            # spacer takes leftover height only when no chart is open
            self.body_layout.setStretch(self._bottom_stretch, 0 if self._open_key else 1)
        for gkey, rows in self._rows.items():
            for row in rows:
                row.set_expanded(gkey == self._open_key)

    @property
    def open_key(self) -> str | None:
        return self._open_key
