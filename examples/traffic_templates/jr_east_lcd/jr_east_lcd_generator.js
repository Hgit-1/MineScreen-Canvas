/* Original JR East-inspired diagrams. No embedded photographs, fonts or operator assets.
 * This file also runs in the MineScreen import sandbox: keep it independent of the DOM. */
var JrEastLcdDemo = (function () {
    "use strict";

    // Inbound loop in JY number order. Minutes to the following station are illustrative.
    var STATIONS = [
        ["東京", "とうきょう", "Tokyo", 2, "JC JK JT"],
        ["神田", "かんだ", "Kanda", 2, "JC JK G"],
        ["秋葉原", "あきはばら", "Akihabara", 2, "JB JK H"],
        ["御徒町", "おかちまち", "Okachimachi", 2, "JK H E"],
        ["上野", "うえの", "Ueno", 2, "JU JK G"],
        ["鶯谷", "うぐいすだに", "Uguisudani", 2, "JK"],
        ["日暮里", "にっぽり", "Nippori", 2, "JJ JK KS"],
        ["西日暮里", "にしにっぽり", "Nishi-Nippori", 2, "JK C"],
        ["田端", "たばた", "Tabata", 3, "JK"],
        ["駒込", "こまごめ", "Komagome", 2, "N"],
        ["巣鴨", "すがも", "Sugamo", 2, "I"],
        ["大塚", "おおつか", "Otsuka", 3, "SA"],
        ["池袋", "いけぶくろ", "Ikebukuro", 2, "JA JS M"],
        ["目白", "めじろ", "Mejiro", 2, ""],
        ["高田馬場", "たかだのばば", "Takadanobaba", 2, "T SS"],
        ["新大久保", "しんおおくぼ", "Shin-Okubo", 2, ""],
        ["新宿", "しんじゅく", "Shinjuku", 2, "JC JA JS"],
        ["代々木", "よよぎ", "Yoyogi", 2, "JB E"],
        ["原宿", "はらじゅく", "Harajuku", 3, "C F"],
        ["渋谷", "しぶや", "Shibuya", 2, "JA JS G"],
        ["恵比寿", "えびす", "Ebisu", 2, "JA JS H"],
        ["目黒", "めぐろ", "Meguro", 2, "N I MG"],
        ["五反田", "ごたんだ", "Gotanda", 2, "A IK"],
        ["大崎", "おおさき", "Ōsaki", 3, "JS JA R"],
        ["品川", "しながわ", "Shinagawa", 2, "JT JK JO"],
        ["高輪ゲートウェイ", "たかなわげーとうぇい", "Takanawa Gateway", 2, "JK"],
        ["田町", "たまち", "Tamachi", 2, "JK A I"],
        ["浜松町", "はままつちょう", "Hamamatsuchō", 2, "JK MO"],
        ["新橋", "しんばし", "Shimbashi", 2, "JT JO G"],
        ["有楽町", "ゆうらくちょう", "Yūrakuchō", 2, "JK Y"]
    ].map(function (row, i) {
        return {code: ("0" + (i + 1)).slice(-2), ja: row[0], kana: row[1], en: row[2],
            minutes: row[3], transfers: row[4] ? row[4].split(" ") : []};
    });
    var LINES = {
        JC: ["F15A22", "中央線快速", "Chūō Line"], JK: ["008ABD", "京浜東北線", "Keihin-Tōhoku Line"],
        JT: ["EF7924", "東海道線", "Tōkaidō Line"], JB: ["D2A100", "中央・総武線", "Chūō-Sōbu Line"],
        JU: ["EF7924", "宇都宮線・高崎線", "Utsunomiya / Takasaki Line"], JJ: ["008873", "常磐線", "Jōban Line"],
        JA: ["008461", "埼京線", "Saikyō Line"], JS: ["D43538", "湘南新宿ライン", "Shōnan-Shinjuku Line"],
        JO: ["145DA4", "横須賀線", "Yokosuka Line"], R: ["117EB7", "りんかい線", "Rinkai Line"],
        G: ["ED8821", "銀座線", "Ginza Line"], H: ["737F89", "日比谷線", "Hibiya Line"],
        E: ["AF1766", "大江戸線", "Ōedo Line"], KS: ["165493", "京成本線", "Keisei Main Line"],
        C: ["009B75", "千代田線", "Chiyoda Line"], N: ["00988E", "南北線", "Namboku Line"],
        I: ["007DC4", "三田線", "Mita Line"], SA: ["C44E86", "都電荒川線", "Toden Arakawa Line"],
        M: ["D52035", "丸ノ内線", "Marunouchi Line"], T: ["008EBA", "東西線", "Tōzai Line"],
        SS: ["1674AE", "西武新宿線", "Seibu Shinjuku Line"], F: ["986343", "副都心線", "Fukutoshin Line"],
        MG: ["008BB0", "東急目黒線", "Tōkyū Meguro Line"], A: ["D44860", "浅草線", "Asakusa Line"],
        IK: ["CE4286", "東急池上線", "Tōkyū Ikegami Line"], MO: ["126399", "東京モノレール", "Tokyo Monorail"],
        Y: ["AA843D", "有楽町線", "Yūrakuchō Line"]
    };
    var PAGES = ["time", "next", "loop", "platform"];
    var MODES = ["japanese", "english", "kana", "mixed"];
    var GREEN = "#FF91D538", DARK = "#FF487919", RED = "#FFD41139", INK = "#FF162039";
    var GRAY = "#FF687185", PALE = "#FFCBD2DF", PAPER = "#FFF5F7FC", WHITE = "#FFFFFFFF";
    var WIDTH = 1280, HEIGHT = 720;

    function chooseRoute(seed) {
        var state = ((Number(seed) || 1) >>> 0) * 1664525 + 1013904223;
        var offset = Math.floor((state >>> 0) / 4294967296 * STATIONS.length);
        return STATIONS.slice(offset).concat(STATIONS.slice(0, offset));
    }

    function stationName(station, mode) {
        return mode === "japanese" || mode === "mixed" ? station.ja : mode === "kana" ? station.kana : station.en;
    }

    // Author in 1280 × 720 design units, then emit only bounded script_scene_v1 primitives.
    function scene() {
        var elements = [];
        function rect(x, y, w, h, color) {
            elements.push({type: "rect", x: x / WIDTH, y: y / HEIGHT, width: w / WIDTH,
                height: h / HEIGHT, color: color});
        }
        function circle(x, y, r, color) {
            elements.push({type: "ellipse", x: (x - r) / WIDTH, y: (y - r) / HEIGHT,
                width: r * 2 / WIDTH, height: r * 2 / HEIGHT, color: color});
        }
        function line(x, y, x2, y2, width, color) {
            elements.push({type: "line", x: x / WIDTH, y: y / HEIGHT, x2: x2 / WIDTH,
                y2: y2 / HEIGHT, size: width / 4, color: color});
        }
        function text(x, y, size, value, width, color, align, weight, angle, vertical) {
            elements.push({type: "text", x: x / WIDTH, y: y / HEIGHT, size: size / 36,
                text: value, max_width: width / WIDTH, color: color || INK, align: align || "left",
                bold: weight !== false, rotation: angle || 0, vertical: !!vertical});
        }
        function badge(x, y, side, code) {
            var b = Math.max(3, side * 0.07);
            rect(x, y, side, side, GREEN);
            rect(x + b, y + b, side - 2 * b, side - 2 * b, WHITE);
            text(x + side / 2, y + side * 0.10, side * 0.34, "JY", side * 0.8, INK, "center");
            text(x + side / 2, y + side * 0.43, side * 0.47, code, side * 0.8, INK, "center");
        }
        // A square-ended stroke and a diamond form the nose without a polygon primitive.
        function train(x, y, size, angle) {
            var dx = Math.cos(angle), dy = Math.sin(angle);
            var cx = x + dx * size * 0.15, cy = y + dy * size * 0.15;
            function shape(radius, color) {
                line(x - dx * radius, y - dy * radius, cx, cy, 2 * radius, color);
                var u = (dx - dy) * radius / 2, v = (dy + dx) * radius / 2;
                line(cx - u, cy - v, cx + u, cy + v, Math.SQRT2 * radius, color);
            }
            shape(size * 0.54, WHITE);
            shape(size * 0.48, RED);
            circle(x, y, size * 0.145, WHITE);
        }
        return {elements: elements, rect: rect, circle: circle, line: line, text: text, badge: badge, train: train};
    }

    function direction(code) {
        if (code < 5 || code >= 29) return ["上野・池袋", "Ueno", "Ikebukuro"];
        if (code < 13) return ["池袋・新宿", "Ikebukuro", "Shinjuku"];
        if (code < 17) return ["新宿・渋谷", "Shinjuku", "Shibuya"];
        if (code < 20) return ["渋谷・品川", "Shibuya", "Shinagawa"];
        if (code < 25) return ["品川・東京", "Shinagawa", "Tokyo"];
        return ["東京・上野", "Tokyo", "Ueno"];
    }

    function header(s, station, next, mode, bound, clock) {
        var en = mode === "english";
        var bands = ["393E46", "343941", "30353D", "2D323A", "292E36", "252A32", "22272F", "1F242C", "1C2129", "191E26", "161B23", "131820"];
        bands.forEach(function (color, i) { s.rect(0, i * 18, WIDTH, 18, "#FF" + color); });
        s.rect(303, 0, 54, 216, GREEN);
        if (en) {
            s.text(18, 17, 32, "Bound for", 260, WHITE, "left", false);
            s.text(18, 64, 51, bound[1] + " &", 269, WHITE);
            s.text(18, 127, 51, bound[2], 269, WHITE);
        } else {
            s.text(14, 87, 54, bound[0], 275, WHITE);
            s.text(278, 155, 37, "方面", 136, WHITE, "right");
        }
        s.text(376, 7, 42, next ? (en ? "Next" : mode === "kana" ? "つぎは" : "次は")
            : (en ? "Now stopping at" : "ただいま"), 470, WHITE);
        s.text(1078, 5, 48, clock, 170, WHITE, "right", false);
        s.text(1253, 10, 34, en ? "Car No. 1" : "1 号車", 148, WHITE, "right");
        var hub = {"01": "TYO", "03": "AKB", "05": "UEN", "07": "NPR", "13": "IKB",
            "17": "SJK", "20": "SBY", "21": "EBS", "24": "OSK", "25": "SGW", "28": "HMC", "29": "SMB"}[station.code];
        s.rect(379, 60, 120, 147, "#FF090D14");
        if (hub) s.text(439, 60, 28, hub, 105, WHITE, "center");
        s.badge(384, hub ? 90 : 78, 110, station.code);
        s.text(886, 65, en ? 124 : 131, next ? "${next}" : "${current}", 720, WHITE, "center");
    }

    function transfers(s, station, en, x, y, width, step) {
        var codes = station.transfers || [];
        if (!codes.length) s.text(x, y, 27, en ? "No transfers" : "乗り換えはありません", width, GRAY);
        codes.forEach(function (code, i) {
            var entry = LINES[code], top = y + i * step;
            s.rect(x, top, 37, 32, "#FF" + entry[0]);
            s.text(x + 18.5, top + 3, 22, code, 33, WHITE, "center");
            s.text(x + 49, top - 1, 29, entry[en ? 2 : 1], width - 49, INK, "left", false);
        });
    }

    function timePage(s, stop, minutes, mode) {
        var en = mode === "english";
        // Overlap successive tangents of a quarter ellipse, widening towards the viewer.
        function point(t) {
            var angle = t * Math.PI / 2;
            return [784 * Math.sin(angle), HEIGHT - (HEIGHT - 216) * Math.cos(angle)];
        }
        var band = "#FFC5CEE4", segments = 88;
        for (var i = 0; i < segments; i++) {
            var a = point(Math.max(0, i - 0.42) / segments), b = point((i + 1) / segments);
            s.line(a[0], a[1], b[0], b[1], 9 + 117 * (i + 1) / segments, band);
        }
        var depth = [0.86, 0.705, 0.57, 0.46, 0.35];
        var labels = [[920, 565, 79], [816, 450, 64], [711, 363, 55], [598, 290, 48], [471, 226, 41]];
        depth.forEach(function (t, n) {
            var p = point(t), row = labels[n], station = stop(n), size = row[2];
            if (n === 0) s.train(p[0], p[1], 88, -1.96);
            else {
                var r = 37 - 4 * n;
                s.circle(p[0], p[1], r, WHITE);
                s.text(p[0], p[1] - r * 0.69, r * 1.24, String(minutes(n)), r * 1.6, INK, "center");
            }
            s.badge(row[0], row[1], size, station.code);
            var x = row[0] + size + 10, name = stationName(station, mode);
            var available = 1260 - x;
            // Keep the narrow foreground label legible instead of squeezing a whole long name.
            var lines = [name];
            if (n < 2 && name.indexOf(" ") > 0) lines = name.split(" ", 2);
            else if (n < 2 && !en && name.length > 6) {
                var split = mode === "kana" ? 4 : 2;
                lines = [name.slice(0, split), name.slice(split)];
            }
            var fontSize = lines.length === 2 ? size * 0.51
                : Math.min(size * 0.89, available / (name.length * (en ? 0.40 : 0.74)));
            lines.forEach(function (line, i) {
                var y = row[1] + (size - fontSize * lines.length) / 2 + i * fontSize;
                s.text(x, y, fontSize, line, available, INK, "left", n === 0);
            });
        });
        s.text(23, 343, 29, en ? "Transfer at" : "お乗り換え", 350, GRAY, "left", false);
        s.text(23, 381, 36, en ? stop(0).en + " Station" : stop(0).ja + "駅", 410);
        transfers(s, stop(0), en, 23, 446, 487, 49);
        s.text(23, 676, 21, en ? "Estimated travel time in minutes, excluding transfers."
            : "数字は所要時間（分）の目安です。乗換時間は含みません。", 660, GRAY, "left", false);
    }

    function vertical(s, x, bottom, height, name, size, color) {
        size = Math.min(size, height / (name.length * 1.15));
        s.text(x, bottom - name.length * size * 1.12, size, name.replace(/ー/g, "丨"),
            size * 1.2, color, "center", true, 0, true);
    }

    function nextPage(s, stop, minutes, mode) {
        var en = mode === "english", i;
        s.rect(24, 454, 480, 78, "#FF838DA3");
        s.rect(504, 454, 752, 78, GREEN);
        for (i = -3; i <= 4; i++) {
            var x = 504 + 144 * i, station = stop(i), name = stationName(station, mode);
            if (en) s.text(x - 16, 425, 35, name, 193, i < 0 ? GRAY : INK, "left", i >= 0, -62);
            else vertical(s, x, 447, 213, name, 42, i < 0 ? GRAY : INK);
            if (i < 0) s.circle(x, 493, 13, PALE);
            else if (i === 0) s.train(x, 493, 78, 0);
            else {
                s.circle(x, 493, 31, WHITE);
                s.text(x, 468, 44, String(minutes(i)), 52, INK, "center");
            }
            s.text(x, 540, 22, "JY " + station.code, 125, i < 0 ? GRAY : DARK, "center");
            (station.transfers || []).forEach(function (code, j) {
                var y = 574 + 30 * j, entry = LINES[code];
                s.rect(x - 63, y, 26, 23, "#FF" + entry[0]);
                s.text(x - 50, y + 1, 17, code, 24, WHITE, "center");
                s.text(x - 31, y, 19, entry[en ? 2 : 1], 103, INK, "left", false);
            });
        }
        s.text(1196, 474, 31, en ? "min" : "分", 78, INK, "center");
        s.text(1250, 680, 20, en ? "Times are approximate. Transfer times not included."
            : "数字は所要時間（分）の目安です。乗換時間は含みません。", 850, GRAY, "right", false);
    }

    function overview(s, route, current, mode) {
        var loop = mode === "english", split = Math.ceil(route.length / 2);
        var top = loop ? 423 : 431, bottom = loop ? 509 : 666;
        var left = 101, right = 1179;
        [top, bottom].forEach(function (y) { s.rect(left - 38, y - 13, right - left + 76, 26, GREEN); });
        if (loop) {
            [left - 38, right + 38].forEach(function (x) {
                s.circle(x, 466, 56, GREEN);
                s.circle(x, 466, 30, PAPER);
                s.rect(x < 640 ? x : x - 56, 436, 56, 60, PAPER);
            });
            s.text(640, 445, 32, "Yamanote Line   •   Inner Loop", 790, DARK, "center");
        } else {
            [top, bottom].forEach(function (y) {
                [1226, 1244].forEach(function (x) {
                    s.line(x, y - 13, x + 13, y, 7, DARK);
                    s.line(x + 13, y, x, y + 13, 7, DARK);
                });
            });
        }
        route.forEach(function (station, i) {
            var first = i < split, reverse = loop && !first;
            var col = first ? i : reverse ? route.length - i - 1 : i - split;
            var x = left + (right - left) * col / ((first ? split : route.length - split) - 1);
            var y = first ? top : bottom, name = mode === "kana" ? station.kana : station.ja;
            if (i === current) s.train(x, y, 43, reverse ? Math.PI : 0);
            else {
                s.circle(x, y, 12, DARK);
                s.circle(x, y, 8, WHITE);
            }
            var limit = reverse ? 166 : 173;
            var size = Math.min(40, limit / (name.length * 1.15));
            vertical(s, x, reverse ? y + 29 + name.length * size * 1.12 : y - 24,
                limit, name, size, i === current ? RED : INK);
        });
    }

    function facility(s, x, kind) {
        s.rect(x - 32, 317, 64, 64, WHITE);
        s.rect(x - 29, 320, 58, 58, INK);
        if (kind === "lift") {
            [-10, 10].forEach(function (d) {
                var y = d < 0 ? 334 : 364;
                s.line(x + d, 333, x + d, 365, 4, WHITE);
                s.line(x + d - 7, y - d, x + d, y, 4, WHITE);
                s.line(x + d + 7, y - d, x + d, y, 4, WHITE);
            });
        } else if (kind === "stairs") {
            for (var i = 0; i < 4; i++) {
                s.rect(x - 20 + 10 * i, 359 - i * 10, 10, 6 + i * 10, WHITE);
            }
        } else {
            s.line(x - 21, 364, x - 9, 364, 7, WHITE);
            s.line(x - 10, 365, x + 11, 341, 7, WHITE);
            s.line(x + 9, 342, x + 21, 342, 7, WHITE);
            s.circle(x - 4, 335, 5, WHITE);
            s.rect(x - 7, 342, 6, 13, WHITE);
        }
    }

    function platformPage(s, station, en) {
        // Conceptual platform; not station-specific wayfinding data.
        s.rect(33, 291, 1214, 126, "#FFD3DAE6");
        ["South Gate", "North Gate"].forEach(function (label, i) {
            var x = 74 + i * 618;
            s.rect(x, 238, 514, 63, "#FFFFC33A");
            s.text(x + 257, 245, 39, en ? label : (i ? "北改札口" : "南改札口"), 484, INK, "center");
        });
        facility(s, 180, "lift"); facility(s, 331, "stairs"); facility(s, 484, "escalator");
        facility(s, 812, "escalator"); facility(s, 991, "stairs"); facility(s, 1112, "lift");
        s.rect(33, 398, 1214, 9, "#FFFFBB23");
        s.rect(33, 417, 1214, 84, INK);
        for (var i = 0; i < 11; i++) {
            var x = 36 + i * 110;
            s.rect(x, 420, 105, 77, i === 10 ? RED : WHITE);
            s.rect(x, 420, 105, 9, GREEN);
            s.text(x + 52, 430, 53, String(11 - i), 93, i === 10 ? WHITE : INK, "center");
        }
        s.text(34, 529, 34, en ? "Transfer at" : "お乗り換え", 255, GRAY);
        s.text(34, 575, 45, en ? station.en : station.ja, 316);
        transfers(s, station, en, 388, 525, 748, 48);
        s.text(1244, 678, 22, en ? "Illustrative platform only • Not for navigation"
            : "ホーム設備・改札の位置はイメージです。", 870, GRAY, "right");
    }

    function createTemplateFromRoute(route, nextIndex, seed, mode, page) {
        if (!route || route.length < 16) route = STATIONS;
        if (MODES.indexOf(mode) < 0) mode = "english";
        if (PAGES.indexOf(page) < 0) page = "next";
        var index = isFinite(nextIndex) ? Math.floor(Number(nextIndex)) || 1 : 1;
        var current = ((index - 1) % route.length + route.length) % route.length;
        function stop(delta) { return route[(current + delta + route.length) % route.length]; }
        function minutes(count) {
            var total = 0;
            for (var n = 0; n < count; n++) total += stop(n).minutes || 2;
            return total;
        }
        var next = page === "next" || page === "platform";
        var bound = direction(Number(stop(0).code));
        var clock = 14 * 60 + 48; // base of the demo timetable
        for (var j = 0; j < STATIONS.length && j < Number(stop(0).code) - 1; j++) clock += STATIONS[j].minutes;
        var s = scene();
        s.rect(0, 0, WIDTH, HEIGHT, PAPER);
        var bodyMode = mode === "mixed" ? "english" : mode;
        if (page === "time") timePage(s, stop, minutes, bodyMode);
        else if (page === "next") nextPage(s, stop, minutes, bodyMode);
        else if (page === "loop") overview(s, route, current, bodyMode);
        else platformPage(s, stop(1), bodyMode === "english");
        header(s, stop(next ? 1 : 0), next, mode, bound, Math.floor(clock / 60) + ":" + ("0" + clock % 60).slice(-2));
        return {
            id: "jr_east_yamanote_lcd_reconstruction", name: "JY · E235 / " + page + " / " + mode,
            layout: "script_scene_v1", scene_profile: "jr_east_lcd_v1",
            background_color: PAPER, text_color: INK, accent_color: GREEN,
            elements: s.elements,
            traffic: {line: "JY Yamanote Line Demo", destination: mode === "english" ? bound[1] + " / " + bound[2] : bound[0],
                current: stationName(stop(0), mode), next: stationName(stop(1), mode),
                eta: minutes(1) + " min", status: "On time"},
            demo: {seed: Number(seed) || 20260726, mode: mode, page: page, next_index: current + 1, stations: route}
        };
    }

    function createTemplate(seed) {
        return createTemplateFromRoute(STATIONS, 24, seed, "mixed", "time");
    }

    return {allStations: STATIONS, pages: PAGES, modes: MODES, chooseRoute: chooseRoute,
        createTemplate: createTemplate, createTemplateFromRoute: createTemplateFromRoute,
        fullStationName: function (s) { return s.ja + " / " + s.en; }, stationName: stationName};
}());

function generate() {
    return JrEastLcdDemo.createTemplate(20260726);
}

if (typeof module === "object" && module && module.exports) module.exports = JrEastLcdDemo;
