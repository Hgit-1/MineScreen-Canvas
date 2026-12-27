package dev.minescreen.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import dev.minescreen.client.compat.MovingStructureCompat.ArrivalPhase;
import dev.minescreen.client.compat.MovingStructureCompat.CarriageTrainStatus;
import dev.minescreen.client.traffic.CreateTrainScheduleService;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;
import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/** Builds the internal E235 diagrams from the same editable fields and train data as the other LCDs. */
final class JrLcdPages {
    private static final int GREEN = 0xFF91D538, WHITE = 0xFFFFFFFF, INK = 0xFF162039;
    private static final int PAPER = 0xFFF5F7FC, RED = 0xFFD41139, GRAY = 0xFF687185;
    private static final int W = 1280, H = 720;
    private static final int OVERVIEW_STOPS = 30;
    static final LcdBoard.Data SAMPLE = new LcdBoard.Data("JY", "東京", "大崎", "品川", "03:00", "山手線", "",
            "品川=京急線,東海道線,横須賀線,東海道新幹線;大崎=埼京線,りんかい線;田町=京浜東北線;浜松町=東京モノレール;新橋=銀座線;東京=中央線");
    private static final List<String> YAMANOTE = List.of("東京", "神田", "秋葉原", "御徒町", "上野", "鶯谷",
            "日暮里", "西日暮里", "田端", "駒込", "巣鴨", "大塚", "池袋", "目白", "高田馬場", "新大久保",
            "新宿", "代々木", "原宿", "渋谷", "恵比寿", "目黒", "五反田", "大崎", "品川", "高輪ゲートウェイ",
            "田町", "浜松町", "新橋", "有楽町");
    private static final List<String> YAMANOTE_EN = List.of("Tokyo", "Kanda", "Akihabara", "Okachimachi", "Ueno",
            "Uguisudani", "Nippori", "Nishi-Nippori", "Tabata", "Komagome", "Sugamo", "Otsuka", "Ikebukuro",
            "Mejiro", "Takadanobaba", "Shin-Okubo", "Shinjuku", "Yoyogi", "Harajuku", "Shibuya", "Ebisu",
            "Meguro", "Gotanda", "Osaki", "Shinagawa", "Takanawa Gateway", "Tamachi", "Hamamatsucho",
            "Shimbashi", "Yurakucho");
    private static final List<String> NAMBU = List.of("川崎", "尻手", "矢向", "鹿島田", "平間", "向河原", "武蔵小杉",
            "武蔵中原", "武蔵新城", "武蔵溝ノ口", "津田山", "久地", "宿河原", "登戸", "中野島", "稲田堤", "矢野口",
            "稲城長沼", "南多摩", "府中本町", "分倍河原", "西府", "谷保", "矢川", "西国立", "立川");
    private static final LinkedHashMap<Key, Template> CACHE = new LinkedHashMap<>(24, 0.75F, true);
    private final List<SceneElement> elements = new ArrayList<>();
    private static Language language;
    private static Labels localized;
    private final Labels labels;
    private final int accent;

    record Labels(String now, String next, String car, String direction, String transfer, String formation,
            String arriving, String held, String waiting, String dwell) {}

    record Ride(ArrivalPhase phase, boolean loop, int color) {
        static Ride from(CarriageTrainStatus train) {
            var profile = ClientTrainProfileState.profile(train.trainId());
            // The Create bridge strips [LOOP] from the display name. A scheduled circuit has
            // onward stops but no passenger-facing terminus (routeSummary in the server bridge).
            boolean loop = profile.circuitRoute() || train.terminalStation().equalsIgnoreCase("@minescreen:loop")
                    || train.schedulePresent() && train.terminalStation().isBlank() && train.upcomingStops().size() > 1;
            return new Ride(train.stationName().isBlank() ? ArrivalPhase.NO_ROUTE : train.phase(), loop,
                    profile.hasLineColor() ? profile.lineColor() : 0);
        }
    }

    private record Key(JrLcdStyle page, LcdBoard.Data data, List<String> stops, int car, int count,
            Ride ride, Labels labels) {}

    private JrLcdPages(Key key) {
        labels = key.labels();
        accent = key.ride().color() != 0 ? key.ride().color() : switch (lineCode(key.data().line())) {
            case "JB", "JN" -> 0xFFFFCE20;
            case "JC" -> 0xFFF15A24;
            case "JK" -> 0xFF35B9ED;
            case "JA" -> 0xFF00A579;
            default -> GREEN;
        };
    }

    static Template resolve(JrLcdStyle style, LcdBoard.Data data, List<String> upcoming, int car,
            int count, boolean arrived, long ticks) {
        return resolve(style, data, upcoming, car, count, arrived, ticks, labels());
    }

    static Template live(JrLcdStyle style, LcdBoard.Data data, List<String> stops,
            CarriageTrainStatus train, long ticks) {
        var ride = Ride.from(train);
        String eta = switch (ride.phase()) {
            case ARRIVED -> train.dwellKnown() ? data.eta() : "";
            case NO_ROUTE, WAITING_SIGNAL -> "";
            default -> train.etaKnown() && train.etaTicks() > 90L * 20L
                    ? "≈ " + ((train.etaTicks() + 1199) / 1200) + " min" : data.eta();
        };
        var fields = new LcdBoard.Data(data.line(), data.destination(), "", data.next(), eta,
                data.notice(), train.serviceType(), data.transfers());
        return resolve(style, fields, stops, train.carriageNumber(), train.carriageCount(), ride, ticks, labels());
    }

    static Labels labels() {
        if (language != Language.getInstance()) {
            localized = new Labels(label("now"), label("next"), label("car"), label("direction"),
                    label("transfer"), label("formation"), label("arriving"), label("held"), label("waiting"), label("dwell"));
            language = Language.getInstance();
        }
        return localized;
    }

    static Template resolve(JrLcdStyle style, LcdBoard.Data data, List<String> upcoming, int car,
            int count, boolean arrived, long ticks, Labels labels) {
        return resolve(style, data, upcoming, car, count,
                new Ride(arrived ? ArrivalPhase.ARRIVED : ArrivalPhase.EN_ROUTE, false, 0), ticks, labels);
    }

    static Template resolve(JrLcdStyle style, LcdBoard.Data data, List<String> upcoming, int car,
            int count, Ride ride, long ticks, Labels labels) {
        // Only the explicit editor sample uses the demo route. Never pad a real schedule with it.
        if (sampleRoute(data) && upcoming.isEmpty() && count == 0 && ride.phase() != ArrivalPhase.NO_ROUTE) {
            upcoming = YAMANOTE.subList(25, 30);
            car = 1;
            count = 11;
            ride = new Ride(ride.phase(), true, ride.color());
        }
        int served = 0;
        for (String stop : upcoming) {
            if (isStop(stop)) served++;
        }
        JrLcdStyle page = style;
        if (ride.phase() == ArrivalPhase.NO_ROUTE) {
            page = JrLcdStyle.NEXT;
            data = new LcdBoard.Data(data.line(), "", "", "", "", data.notice(), "");
            upcoming = List.of();
        } else if (style == JrLcdStyle.AUTO) {
            int pages = served < 4 ? 2 : ride.loop() && served <= OVERVIEW_STOPS ? 4 : 3;
            page = switch (ride.phase()) {
                case ARRIVED -> count > 0 ? JrLcdStyle.PLATFORM : JrLcdStyle.NEXT;
                case APPROACHING, WAITING_SIGNAL -> JrLcdStyle.TIME;
                default -> style.page(Math.floorMod(ticks, pages * 100L), false);
            };
        }
        // Joining the two ends of a partial window would invent a direct connection.
        if (page == JrLcdStyle.RING && served > OVERVIEW_STOPS) page = JrLcdStyle.ROUTE;
        var key = new Key(page, data, List.copyOf(upcoming), car, count, ride, labels);
        Template result = CACHE.get(key);
        if (result == null) {
            result = new JrLcdPages(key).build(key);
            if (CACHE.size() >= 24) CACHE.pollFirstEntry();
            CACHE.put(key, result);
        }
        return result;
    }

    static boolean sampleRoute(LcdBoard.Data data) {
        return data.line().equals(SAMPLE.line()) && data.destination().equals(SAMPLE.destination())
                && data.from().equals(SAMPLE.from()) && data.next().equals(SAMPLE.next())
                && data.eta().equals(SAMPLE.eta()) && data.notice().equals(SAMPLE.notice());
    }

    private static String label(String key) {
        return Component.translatable("screen.minescreen.lcd.jr." + key).getString();
    }

    private Template build(Key key) {
        var d = key.data();
        // Create supplies either an entire leg (including already served stations) or a suffix.
        // Anchor before taking a window; prepending the next stop to a full leg reverses travel.
        List<String> stops = new ArrayList<>();
        for (String stop : key.stops()) addStop(stops, stop);
        int active = indexOf(stops, d.next());
        if (active < 0) {
            var prefix = new ArrayList<String>();
            addStop(prefix, d.from());
            addStop(prefix, d.next());
            active = Math.max(0, prefix.size() - 1);
            for (String stop : stops) addStop(prefix, stop);
            stops = prefix;
        } else {
            stops.set(active, d.next().trim());
        }
        if (!key.ride().loop()) {
            int end = indexOf(stops.subList(active, stops.size()), d.destination());
            if (end >= 0) stops = stops.subList(0, active + end + 1);
            else addStop(stops, d.destination());
        }
        if (stops.isEmpty()) stops.add("—");
        String station = stops.get(active);
        rect(0, 0, W, H, PAPER);
        String direction = direction(key, stops, active);
        header(key, station, direction);
        var transfers = new JrTransfers(d.notice(), d.transfers());
        var lines = transfers.at(station);
        if (key.ride().phase() == ArrivalPhase.NO_ROUTE) {
            text(640, 387, 58, labels.waiting(), 1150, GRAY);
            text(640, 538, 38, d.notice(), 1150, INK);
        } else switch (key.page()) {
            case TIME -> time(stops, active, d, direction, lines);
            case NEXT -> {
                int start = Math.clamp(active - 3, 0, Math.max(0, stops.size() - 8));
                next(stops.subList(start, Math.min(stops.size(), start + 8)), active - start, d, lines);
            }
            case ROUTE, RING -> {
                boolean sample = sampleRoute(d) && key.stops().equals(YAMANOTE.subList(25, 30));
                if (sample) {
                    stops = YAMANOTE;
                    active = YAMANOTE.indexOf(station);
                }
                int start = Math.clamp(active - 14, 0, Math.max(0, stops.size() - OVERVIEW_STOPS));
                overview(stops.subList(start, Math.min(stops.size(), start + OVERVIEW_STOPS)), active - start,
                        key.page() == JrLcdStyle.RING && stops.size() > 1 && stops.size() <= OVERVIEW_STOPS, transfers);
            }
            case PLATFORM -> platform(key, station, lines);
            case AUTO -> throw new IllegalStateException("Unresolved automatic page");
        }
        Template t = key.page().template;
        return new Template(t.id(), t.name(), t.backgroundColor(), t.textColor(), accent,
                t.layout(), null, null, List.copyOf(elements), t.textSequence(), t.metadata());
    }

    private static int indexOf(List<String> stops, String station) {
        if (station.isBlank()) return -1;
        for (int i = 0; i < stops.size(); i++) {
            if (station.trim().equalsIgnoreCase(stops.get(i))) return i;
        }
        String base = CreateTrainScheduleService.extractBaseStationName(station);
        for (int i = 0; i < stops.size(); i++) {
            if (base.equalsIgnoreCase(CreateTrainScheduleService.extractBaseStationName(stops.get(i)))
                    && (!CreateTrainScheduleService.hasExplicitPlatformSuffix(station)
                    || !CreateTrainScheduleService.hasExplicitPlatformSuffix(stops.get(i)))) return i;
        }
        return -1;
    }

    private static boolean isStop(String value) {
        return value != null && !value.isBlank() && !value.stripLeading().startsWith("~");
    }

    private static void addStop(List<String> stops, String value) {
        if (!isStop(value)) return;
        String name = value.trim();
        if (stops.isEmpty() || !stops.getLast().equalsIgnoreCase(name)) stops.add(name);
    }

    private static String direction(Key key, List<String> stops, int active) {
        if (sampleRoute(key.data())) return "品川・東京";
        String destination = key.data().destination();
        if (!key.ride().loop() || !destination.isBlank() || stops.size() < 2) return destination;
        int first = key.ride().phase() == ArrivalPhase.ARRIVED ? active + 1 : active;
        return String.join("・", stops.subList(first, Math.min(first + 2, stops.size())));
    }

    private void header(Key key, String station, String direction) {
        var d = key.data();
        ArrivalPhase phase = key.ride().phase();
        for (int i = 0; i < 12; i++) rect(0, i * 18, W, 18, 0xFF393E46 - 0x030303 * i);
        rect(303, 0, 54, 216, accent);
        if (!d.lead().isBlank() && !direction.isBlank()) {
            rect(20, 14, 262, 66, WHITE);
            text(151, 20, 50, d.lead(), 248, INK);
        } else text(150, direction.isBlank() ? 76 : 24, 45, d.line(), 270, WHITE);
        text(150, 99, 56, direction, 272, WHITE);
        String lead = switch (phase) {
            case NO_ROUTE -> "";
            case ARRIVED -> labels.now();
            case APPROACHING -> labels.arriving();
            case WAITING_SIGNAL -> labels.held();
            default -> labels.next();
        };
        left(377, 8, 40, lead, 425, WHITE);
        String time = d.eta();
        if (phase == ArrivalPhase.ARRIVED && !time.isBlank()) time = labels.dwell() + " " + time;
        if (phase != ArrivalPhase.WAITING_SIGNAL && phase != ArrivalPhase.NO_ROUTE) {
            text(965, 6, 44, time, 250, WHITE);
        }
        if (key.car() > 0) text(1184, 11, 33, labels.car() + " " + key.car(), 155, WHITE);
        String code = lineCode(d.line());
        int number = stationNumber(code, station);
        String hub = switch (code.equals("JY") ? number : 0) {
            case 1 -> "TYO";
            case 3 -> "AKB";
            case 5 -> "UEN";
            case 7 -> "NPR";
            case 13 -> "IKB";
            case 17 -> "SJK";
            case 20 -> "SBY";
            case 21 -> "EBS";
            case 24 -> "OSK";
            case 25 -> "SGW";
            case 28 -> "HMC";
            case 29 -> "SMB";
            default -> "";
        };
        text(436, 56, 28, hub, 107, WHITE);
        badge(380, hub.isEmpty() ? 78 : 90, 112, code, number);
        text(886, 65, 123, station, 720, WHITE);
    }

    private static String lineCode(String line) {
        if (line.equalsIgnoreCase("JY") || line.contains("山手線") || line.contains("山手线")) return "JY";
        if (line.equalsIgnoreCase("JN") || line.contains("南武線") || line.contains("南武线")) return "JN";
        return line;
    }

    private static int stationNumber(String code, String station) {
        String base = CreateTrainScheduleService.extractBaseStationName(station);
        if (code.equals("JN")) return NAMBU.indexOf(base) + 1;
        if (!code.equals("JY")) return 0;
        int number = YAMANOTE.indexOf(base) + 1;
        if (number > 0) return number;
        String latin = base.replace('ō', 'o').replace('Ō', 'O').replace('ū', 'u');
        for (int i = 0; i < YAMANOTE_EN.size(); i++) {
            if (YAMANOTE_EN.get(i).equalsIgnoreCase(latin)) return i + 1;
        }
        return 0;
    }

    private void badge(double x, double y, double side, String line, int number) {
        double inset = side * 0.075;
        rect(x, y, side, side, accent);
        rect(x + inset, y + inset, side - inset * 2, side - inset * 2, WHITE);
        double cx = x + side / 2;
        if (number > 0) {
            text(cx, y + side * 0.09, side * 0.32, line, side * 0.8, INK);
            text(cx, y + side * 0.43, side * 0.44, number < 10 ? "0" + number : "" + number, side * 0.8, INK);
        } else {
            text(cx, y + side * 0.24, side * 0.5, line.isBlank() || line.length() > 5 ? "JR" : line,
                    side * 0.8, INK);
        }
    }

    private void time(List<String> stops, int active, LcdBoard.Data data, String direction, List<String> lines) {
        for (int i = 0; i < 88; i++) {
            double a = Math.max(0, i - 0.42) * Math.PI / 176, b = (i + 1) * Math.PI / 176;
            line(784 * Math.sin(a), H - 504 * Math.cos(a), 784 * Math.sin(b), H - 504 * Math.cos(b),
                    9 + 117 * (i + 1) / 88.0, 0xFFC5CEE4);
        }
        double[] depth = {0.86, 0.705, 0.57, 0.46, 0.35};
        int[] offset = {914, 816, 711, 598, 471};
        int[] top = {564, 450, 363, 290, 226};
        int[] sizes = {79, 64, 55, 48, 41};
        for (int i = 0; i < Math.min(5, stops.size() - active); i++) {
            double angle = depth[i] * Math.PI / 2;
            double x = 784 * Math.sin(angle), y = H - 504 * Math.cos(angle);
            if (i == 0) marker(x, y, 84, -1.96);
            else {
                int r = 37 - 4 * i;
                circle(x, y, r, WHITE);
                // Only the illustrated journey has per-stop travel times. A stop index is not an ETA.
                if (sampleRoute(data)) text(x, y - r * 0.63, r * 1.2, Integer.toString(2 * i + 3), r * 1.6, INK);
                else circle(x, y, r * 0.5, accent);
            }
            String name = stops.get(active + i);
            String code = lineCode(data.line());
            int number = stationNumber(code, name);
            int start = offset[i];
            if (number > 0) {
                badge(start, top[i], sizes[i], code, number);
                start += sizes[i] + 10;
            }
            arcLabel(start, top[i], sizes[i], name);
        }
        if (!lines.isEmpty()) {
            left(30, 335, 33, labels.transfer(), 378, GRAY);
            for (int i = 0; i < Math.min(4, lines.size()); i++) {
                int y = 391 + i * 60;
                rect(32, y + 5, 10, 38, accent);
                String name = i == 3 ? String.join(" / ", lines.subList(i, lines.size())) : lines.get(i);
                left(60, y, 41, name, 406 + 30 * i, INK);
            }
            left(30, 656, 30, data.notice(), 550, GRAY);
            return;
        }
        if (!direction.isBlank()) {
            left(30, 346, 31, labels.direction(), 340, GRAY);
            left(30, 396, 49, direction, 425, INK);
        }
        left(30, 493, 36, data.notice(), 490, INK);
        left(30, 619, 33, data.from(), 572, GRAY);
    }

    private void arcLabel(int x, int y, int height, String name) {
        int width = 1260 - x;
        int length = name.codePointCount(0, name.length());
        boolean cjk = name.codePoints().anyMatch(cp -> cp >= 0x3000);
        double size = height * 0.88;
        if (length * size * (cjk ? 0.79 : 0.48) > width || cjk && height >= 64 && length > 6) {
            int mid = name.offsetByCodePoints(0, length / 2);
            int before = name.lastIndexOf(' ', mid), after = name.indexOf(' ', mid);
            int split = before < 0 ? after : after < 0 || mid - before < after - mid ? before : after;
            if (split < 1 && cjk) {
                split = mid;
                // Prefer a natural script boundary, e.g. 高輪 / ゲートウェイ.
                for (int i = 1; i < length; i++) {
                    int index = name.offsetByCodePoints(0, i);
                    if (Character.UnicodeScript.of(name.codePointBefore(index)) == Character.UnicodeScript.HAN
                            && Character.UnicodeScript.of(name.codePointAt(index)) == Character.UnicodeScript.KATAKANA) {
                        split = index;
                        break;
                    }
                }
            }
            if (split > 0) {
                left(x, y - 1, height * 0.49, name.substring(0, split).trim(), width, INK);
                left(x, y + height * 0.52, height * 0.49, name.substring(split).trim(), width, INK);
                return;
            }
        }
        left(x, y + (height - size) / 2, size, name, width, INK);
    }

    private void next(List<String> stops, int active, LcdBoard.Data data, List<String> lines) {
        int count = Math.min(8, stops.size());
        double step = count == 1 ? 0 : 1030.0 / (count - 1);
        double start = count == 1 ? 620 : 85;
        rect(30, 476, 1220, 72, accent);
        if (active > 0) rect(30, 476, start + active * step - 30, 72, 0xFF838DA3);
        for (int i = 0; i < count; i++) {
            double x = start + i * step;
            stopLabel(x, 452, stops.get(i), 209, i == active ? RED : i < active ? GRAY : INK, false);
            if (i == active) marker(x, 512, 75, 0);
            else circle(x, 512, 21, WHITE);
        }
        text(start + step * active, 558, 37, data.eta(), 155, INK);
        if (!lines.isEmpty()) transferBand(lines, 607);
        text(640, lines.isEmpty() ? 637 : 669, 38, data.notice(), 1180, INK);
    }

    private void transferBand(List<String> lines, int y) {
        rect(32, y, 194, 54, INK);
        text(129, y + 6, 36, labels.transfer(), 176, WHITE);
        left(248, y + 3, 40, String.join("  /  ", lines), 985, INK);
    }

    private void overview(List<String> stops, int active, boolean ring, JrTransfers transfers) {
        boolean single = !ring && stops.size() <= 8;
        int split = single ? stops.size() : (stops.size() + 1) / 2;
        if (ring) {
            for (int x : new int[]{62, 1218}) {
                circle(x, 466, 56, accent);
                circle(x, 466, 30, PAPER);
            }
            rect(62, 410, 1156, 112, PAPER);
        }
        for (int row = 0; row < 2; row++) {
            int first = row * split, count = Math.min(split, stops.size() - first);
            if (count == 0 && !ring) break;
            boolean reverse = ring && row == 1;
            int y = single ? 540 : ring ? 423 + 86 * row : 430 + 235 * row;
            rect(62, y - 13, 1156, 26, accent);
            if (!ring && active > first) {
                double end = active >= first + count ? 1218 : 100 + 1080.0 * (active - first) / (count - 1);
                rect(62, y - 13, end - 62, 26, 0xFF838DA3);
            }
            for (int i = 0; i < count; i++) {
                double x = count == 1 ? 640 : 100 + 1080.0 * i / (count - 1);
                if (reverse) x = W - x;
                boolean selected = first + i == active;
                if (selected) marker(x, y, 43, reverse ? Math.PI : 0);
                else if (!transfers.at(stops.get(first + i)).isEmpty()) {
                    circle(x, y, 17, INK);
                    circle(x, y, 12, WHITE);
                } else circle(x, y, 10, WHITE);
                stopLabel(x, y + (reverse ? 27 : -26), stops.get(first + i), single ? 240 : 165,
                        selected ? RED : !ring && first + i < active ? GRAY : INK, reverse);
            }
        }
    }

    private void stopLabel(double x, double y, String name, int height, int color, boolean below) {
        boolean vertical = name.chars().anyMatch(c -> c >= 0x3000);
        double size = vertical ? Math.min(39, height / (1.13 * name.codePointCount(0, name.length()))) : 30;
        if (vertical && !below) y -= name.codePointCount(0, name.length()) * size * 1.12;
        if (!vertical) x += below ? 16 : -16;
        addText(x, y, size, name, vertical ? 48 : height, color,
                vertical ? "center" : below ? "right" : "left", vertical ? 0 : -69, vertical);
    }

    private void platform(Key key, String station, List<String> lines) {
        int count = Math.clamp(key.count(), 1, 24);
        int first = Math.clamp(key.car() - count + 1, 1, Math.max(1, key.count() - count + 1));
        rect(32, 265, 1216, 150, 0xFFD3DAE6);
        rect(32, 392, 1216, 10, 0xFFFFBB23);
        for (int x : new int[]{150, 1060}) {
            rect(x, 293, 68, 68, INK);
            for (int step = 0; step < 4; step++) {
                rect(x + 12 + step * 11, 340 - step * 11, 11, 7 + step * 11, WHITE);
            }
        }
        text(640, 300, 54, station, 774, INK);
        double step = 1216.0 / count;
        for (int i = 0; i < count; i++) {
            int car = first + i;
            double x = 32 + step * i;
            boolean selected = key.car() == car;
            rect(x, 416, step, 85, INK);
            rect(x + 3, 419, step - 6, 79, selected ? RED : WHITE);
            rect(x + 3, 419, step - 6, 9, accent);
            text(x + step / 2, 433, 50, key.count() > 0 ? Integer.toString(car) : key.data().line(),
                    step - 14, selected ? WHITE : INK);
        }
        if (!lines.isEmpty()) transferBand(lines, 523);
        text(640, lines.isEmpty() ? 537 : 590, 45, key.data().notice(), 1170, INK);
        text(640, lines.isEmpty() ? 626 : 661, 33, labels.formation(), 1140, GRAY);
    }

    private void marker(double x, double y, double size, double angle) {
        double dx = Math.cos(angle), dy = Math.sin(angle);
        double cx = x + dx * size * 0.15, cy = y + dy * size * 0.15;
        for (int color : new int[]{WHITE, RED}) {
            double radius = size * (color == WHITE ? 0.54 : 0.48);
            line(x - dx * radius, y - dy * radius, cx, cy, radius * 2, color);
            double u = (dx - dy) * radius / 2, v = (dy + dx) * radius / 2;
            line(cx - u, cy - v, cx + u, cy + v, Math.sqrt(2) * radius, color);
        }
        circle(x, y, size * 0.145, WHITE);
    }

    private void rect(double x, double y, double w, double h, int color) {
        elements.add(new SceneElement("rect", x / W, y / H, 0, 0, w / W, h / H,
                0, color, 1, 0, "", "left", false, false));
    }

    private void circle(double x, double y, double r, int color) {
        elements.add(new SceneElement("ellipse", (x - r) / W, (y - r) / H, 0, 0,
                2 * r / W, 2 * r / H, 0, color, 1, 0, "", "left", false, false));
    }

    private void line(double x, double y, double x2, double y2, double width, int color) {
        elements.add(new SceneElement("line", x / W, y / H, x2 / W, y2 / H, 0, 0,
                0, color, (float) width / 4, 0, "", "left", false, false));
    }

    private void left(double x, double y, double size, String value, double width, int color) {
        addText(x, y, size, value, width, color, "left", 0, false);
    }

    private void text(double x, double y, double size, String value, double width, int color) {
        addText(x, y, size, value, width, color, "center", 0, false);
    }

    private void addText(double x, double y, double size, String value, double width, int color,
            String align, float rotation, boolean vertical) {
        if (value.isBlank()) return;
        elements.add(new SceneElement("text", x / W, y / H, 0, 0, 0, 0, width / W,
                color, (float) size / 36, rotation, value, align, vertical, true));
    }
}
