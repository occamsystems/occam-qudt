package com.occamsystems.qudt;

import com.occamsystems.qudt.predefined.QuantityKinds;
import com.occamsystems.qudt.predefined.Units;
import com.occamsystems.qudt.predefined.units.D1Units;
import com.occamsystems.qudt.predefined.units.H1Units;
import com.occamsystems.qudt.predefined.units.L3Units;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Copyright (c) 2024-2026 Occam Systems, Inc. */
public class UnitIndex {

  public static final Predicate<String> TEST_COMPOSITE =
      Pattern.compile(".*[0-9\\*/].*").asMatchPredicate();
  public static final Logger log = Logger.getLogger(UnitIndex.class.getName());
  private List<LiteralUnit> simpleUnits = null;
  private Map<String, LiteralUnit> simpleSymbolMap = null;
  private final Map<String, Queue<LiteralUnit>> symbolMap = new ConcurrentHashMap<>();
  private Map<DimensionVector, List<QuantityKind>> qkByDv;
  private final Map<String, Collection<LiteralUnit>> runtimeUnits = new ConcurrentHashMap<>();

  private static final String SIMPLE_NUMBER_REGEX = "[-+]?[\\d,]*(\\.\\d+)?";
  private static final String NUMBER_REGEX = SIMPLE_NUMBER_REGEX + "([eE][-+]?\\d+)?";
  private static final String UNIT_REGEX =
      "(?<name>([^-+.\\d]+))(?<exponent>(" + SIMPLE_NUMBER_REGEX + "))?";
  private static final Pattern UNIT_PATTERN = Pattern.compile(UNIT_REGEX);

  private static final String QTY_REGEX = "(?<value>(" + NUMBER_REGEX + "))( )*(?<unit>(.*))";

  private static final Pattern QTY_PATTERN = Pattern.compile(QTY_REGEX);

  private final Map<DimensionVector, List<LiteralUnit>> preferredUnits = new ConcurrentHashMap<>(3);

  /**
   * Creates a new unit index.
   *
   * @param preferredUnits Optionally specify units that should be preferentially selected in the
   *     case of ambiguity.
   */
  public UnitIndex(LiteralUnit... preferredUnits) {
    this.preferUnit(D1Units.UNITLESS.u);
    this.preferUnit(H1Units.K.u);
    this.preferUnit(L3Units.L.u);

    for (int i = 0; i < preferredUnits.length; i++) {
      preferUnit(preferredUnits[i]);
    }
  }

  public void preferUnit(LiteralUnit unit) {
    assert unit != null;

    this.preferredUnits.computeIfAbsent(unit.dv(), k -> new ArrayList<>(2)).add(unit);
  }

  /**
   * Returns a list of units that are neither powers nor explicit compositions of other units. For
   * example, N and km are simple units, while m/s and m2 are not.
   */
  List<LiteralUnit> simpleUnits() {
    if (simpleUnits == null) {
      simpleUnits =
          Units.byDV.values().stream()
              .flatMap(Arrays::stream)
              .filter(unit -> !TEST_COMPOSITE.test(toKeyboardChars(unit.symbol())))
              .filter(unit -> !(unit.dv().isEmpty() && unit.conversionMultiplier() == 1.))
              .toList();
    }

    return simpleUnits;
  }

  public Map<String, LiteralUnit> simpleSymbolMap() {
    if (this.simpleSymbolMap == null) {
      List<LiteralUnit> simpleUnits = this.simpleUnits();
      this.simpleSymbolMap = new HashMap<>(simpleUnits.size());
      for (LiteralUnit simpleUnit : simpleUnits) {
        String key = toKeyboardChars(simpleUnit.symbol());
        if (simpleSymbolMap.containsKey(key)) {
          LiteralUnit prev = simpleSymbolMap.get(key);

          if (!prev.equivalent(simpleUnit)) {
            boolean prefSu = false;
            boolean prefPrev = false;

            if (this.preferredUnits.containsKey(simpleUnit.dv())) {
              prefSu = this.preferredUnits.get(simpleUnit.dv()).contains(simpleUnit);
            }
            if (this.preferredUnits.containsKey(prev.dv())) {
              prefPrev = this.preferredUnits.get(prev.dv()).contains(prev);
            }

            int suQk =
                kindsByDimensionVector()
                    .getOrDefault(simpleUnit.dv(), Collections.emptyList())
                    .size();
            int pQk =
                kindsByDimensionVector().getOrDefault(prev.dv(), Collections.emptyList()).size();

            if (prefSu && !prefPrev) {
              log.fine(
                  "Explicitly resolve symbol collision on "
                      + key
                      + " = "
                      + prev.label()
                      + " and <"
                      + simpleUnit.label()
                      + ">");
              simpleSymbolMap.put(key, simpleUnit);
            } else if (!prefSu && prefPrev) {
              log.fine(
                  "Explicitly resolve symbol collision on "
                      + key
                      + " = <"
                      + prev.label()
                      + "> and "
                      + simpleUnit.label());
            } else if (suQk > pQk) {
              log.fine(
                  "Automatically resolve symbol collision on "
                      + key
                      + " = "
                      + prev.label()
                      + " and <"
                      + simpleUnit.label()
                      + ">");
              simpleSymbolMap.put(key, simpleUnit);
            } else {
              log.fine(
                  "Automatically resolve symbol collision on "
                      + key
                      + " = <"
                      + prev.label()
                      + "> and "
                      + simpleUnit.label());
            }
          }
        } else {
          simpleSymbolMap.put(key, simpleUnit);
        }
      }
    }

    return this.simpleSymbolMap;
  }

  public Map<DimensionVector, List<QuantityKind>> kindsByDimensionVector() {
    if (qkByDv == null) {
      qkByDv =
          Arrays.stream(QuantityKinds.values())
              .map(qke -> qke.qk)
              .collect(Collectors.groupingBy(qk -> qk.dimensionVector));
    }

    return qkByDv;
  }

  /**
   * Demands a LiteralUnit whose definition exactly matches the provided unit, following the logic
   * for exactMatch. If no such LiteralUnit exists, one will be created from the Aggregate returned
   * by exactMatch.
   */
  public LiteralUnit demandExactLiteral(Unit base, String namespace) {
    if (base instanceof LiteralUnit lu) {
      return lu;
    }

    Optional<LiteralUnit> match = this.exactMatch(base);

    if (match.isPresent()) {
      return match.get();
    }

    AggregateUnit unit = this.decomposeAsAggregate(base);

    LiteralUnit literalUnit =
        new LiteralUnit(
            unit.label(),
            namespace + toKeyboardChars(unit.symbol()),
            unit.symbol(),
            unit.dv(),
            unit.conversionOffset(),
            unit.conversionMultiplier());

    this.registerUnit(literalUnit);
    return literalUnit;
  }

  /**
   * Demands a LiteralUnit whose definition exactly matches the provided symbol, following the logic
   * for exactMatch. If no such LiteralUnit exists, one will be created from the Aggregate returned
   * by exactMatch.
   */
  public LiteralUnit demandExactLiteral(String symbol, String namespace) {
    Unit unit = this.exactMatch(symbol);

    if (unit instanceof LiteralUnit lu) {
      return lu;
    }

    LiteralUnit literalUnit =
        new LiteralUnit(
            unit.label(),
            namespace + toKeyboardChars(unit.symbol()),
            unit.symbol(),
            unit.dv(),
            unit.conversionOffset(),
            unit.conversionMultiplier());

    this.registerUnit(literalUnit);
    return literalUnit;
  }

  /**
   * Finds a unit whose definition exactly matches the provided symbol. This does not necessarily
   * mean that symbol of the returned unit will be exactly the provided symbol.
   */
  public Unit exactMatch(String symbol) {
    String keys = toKeyboardChars(symbol);

    if (this.symbolMap.containsKey(keys)) {
      return this.symbolMap.get(keys).peek();
    }

    AggregateUnit aggregateUnit = parseAsAggregateUnit(symbol);
    Optional<LiteralUnit> literalUnit = exactMatch(aggregateUnit);

    if (literalUnit.isPresent()) {
      LiteralUnit lu = literalUnit.get();
      this.registerUnit(lu);
      return lu;
    } else {
      return aggregateUnit;
    }
  }

  /**
   * Returns a literal unit whose dimension vector and conversion exactly match the base unit. If
   * the base unit is already a LiteralUnit, it will just return the base unit.
   */
  public Optional<LiteralUnit> exactMatch(Unit base) {
    if (base instanceof LiteralUnit lu) {
      return Optional.of(lu);
    }

    if (base instanceof AggregateUnit agg && agg.trivial()) {
      return Optional.of(agg.trivialToLiteral());
    }

    if (this.preferredUnits.containsKey(base.dv())) {
      Optional<LiteralUnit> preferredMatch =
          exactMatch(base, this.preferredUnits.get(base.dv()).stream());
      if (preferredMatch.isPresent()) {
        return preferredMatch;
      }
    }

    LiteralUnit[] matches = Units.byDV.getOrDefault(base.dv().indexCode(), new LiteralUnit[] {});
    Collection<LiteralUnit> runtimeMatches =
        this.runtimeUnits.getOrDefault(base.dv().indexCode(), Collections.emptyList());

    return exactMatch(base, Stream.concat(Arrays.stream(matches), runtimeMatches.stream()));
  }

  private Optional<LiteralUnit> exactMatch(Unit base, Stream<LiteralUnit> candidates) {
    double cm = base.conversionMultiplier();
    double co = base.conversionOffset();

    return candidates
        .filter(u -> cm == u.conversionMultiplier() && co == u.conversionOffset())
        .min(
            Comparator.comparing(u -> ((Unit) u).symbol().length())
                .thenComparing(u -> symbolicDifference(base, (Unit) u))
                .thenComparing(u -> ((Unit) u).symbol()));
  }

  private int symbolicDifference(Unit base, Unit other) {
    String bs = toKeyboardChars(base.symbol());
    String os = toKeyboardChars(other.symbol());
    if (bs.equals(os)) {
      return 0;
    }

    return editDistance(bs, os);
  }

  private static int editDistance(String x, String y) {
    int[][] dp = new int[x.length() + 1][y.length() + 1];

    for (int i = 0; i <= x.length(); i++) {
      for (int j = 0; j <= y.length(); j++) {
        if (i == 0) {
          dp[i][j] = j;
        } else if (j == 0) {
          dp[i][j] = i;
        } else {
          dp[i][j] =
              Math.min(
                  Math.min(
                      dp[i - 1][j - 1] + costOfSubstitution(x.charAt(i - 1), y.charAt(j - 1)),
                      dp[i - 1][j] + 1),
                  dp[i][j - 1] + 1);
        }
      }
    }

    return dp[x.length()][y.length()];
  }

  static int costOfSubstitution(char a, char b) {
    return a == b ? 0 : 1;
  }

  /**
   * If the unit is not already a LiteralUnit, returns the best matched unit from among predefined
   * units. Match quality is defined as similarity of conversion multiplier, then symbolic
   * concision. (e.g., L is preferred to dm3.) This will be null if and only if the dimension vector
   * of the supplied unit has no predefined units.
   */
  public LiteralUnit bestPredefinedMatch(Unit base) {
    if (base instanceof LiteralUnit lu) {
      return lu;
    }

    LiteralUnit[] matches = Units.byDV.getOrDefault(base.dv().indexCode(), new LiteralUnit[] {});
    Collection<LiteralUnit> runtimeMatches =
        this.runtimeUnits.getOrDefault(base.dv().indexCode(), Collections.emptyList());

    double baseConvLog = Math.log(base.conversionMultiplier());
    return Stream.concat(Arrays.stream(matches), runtimeMatches.stream())
        .min(
            Comparator.comparing(
                    u -> Math.abs(Math.log(((Unit) u).conversionMultiplier()) - baseConvLog))
                .thenComparing(u -> ((Unit) u).symbol().length()))
        .orElse(null);
  }

  public static String toKeyboardChars(String symbol) {
    return symbol
        .chars()
        .mapToObj(
            c -> {
              if (c == 185) {
                return '1'; // Handle 1 to superscript
              } else if (c == 178 || c == 179) {
                return (char) (c - 128); // Handle 2-3 to superscript
              } else if (c == (8256 + 48) || (c > (8256 + 51) && c < (8256 + 58))) {
                return (char) (c - 8256); // Handle 4-0 to superscript
              } else if (c == 0x207b) {
                return '-';
              } else if (((int) '⋅') == c || 183 == c) {
                return '*';
              } else if (((int) '°') == c) {
                return "deg";
              } else if (((int) 'Ω') == c || (((int) 'Ω') == c)) {
                return "ohm";
              } else if (((int) '℧') == c) {
                return "mho";
              } else if (((int) 'μ') == c || (((int) 'µ') == c)) {
                return 'u';
              } else if (((int) 'χ') == c) {
                return "chi";
              } else if (((int) 'ᵣ') == c) {
                return 'r';
              } else if (((int) 'ₚ') == c) {
                return 'p';
              } else if (((int) 'ᵨ') == c) {
                return 'g';
              } else if (((int) 'Å') == c) {
                return "Ao";
              } else if (((int) '₂') == c) {
                return '2';
              } else if (((int) '₀') == c) {
                return '0';
              } else if (((int) 'γ') == c) {
                return "gamma";
              }

              return (char) c;
            })
        .collect(StringBuilder::new, StringBuilder::append, StringBuilder::append)
        .toString();
  }

  public static String sansDegree(String symbol) {
    return symbol.replace("°C", "C").replace("°F", "F");
  }

  public Stream<LiteralUnit> units() {
    return Stream.concat(
        Units.byDV.values().stream().flatMap(Arrays::stream),
        this.runtimeUnits.values().stream().flatMap(Collection::stream));
  }

  public LiteralUnit predefinedUnitBySymbol(String symbol) {
    return this.units()
        .filter(u -> u.symbol().equals(symbol) || toKeyboardChars(u.symbol()).equals(symbol))
        .min(this::preferredUnit)
        .orElse(null);
  }

  private int preferredUnit(Unit u1, Unit u2) {
    boolean pref1 = false;
    boolean pref2 = false;

    if (this.preferredUnits.containsKey(u1.dv())) {
      pref1 = this.preferredUnits.get(u1.dv()).contains(u1);
    }

    if (this.preferredUnits.containsKey(u2.dv())) {
      pref2 = this.preferredUnits.get(u2.dv()).contains(u2);
    }

    if (pref1 && !pref2) {
      return -1;
    }
    if (!pref1 && pref2) {
      return 1;
    }

    int suQk = kindsByDimensionVector().getOrDefault(u1.dv(), Collections.emptyList()).size();
    int pQk = kindsByDimensionVector().getOrDefault(u2.dv(), Collections.emptyList()).size();

    if (suQk != pQk) {
      return suQk - pQk;
    }

    return u1.hashCode() - u2.hashCode();
  }

  public AggregateUnit decomposeAsAggregate(Unit unit) {
    if (unit instanceof LiteralUnit lu) {
      return parseAsAggregateUnit(lu.symbol());
    } else {
      AggregateUnit agg = (AggregateUnit) unit;
      Map<Unit, SmallFraction> map = new HashMap<>();
      agg.components.forEach((lu, exp) -> map.put(decomposeAsAggregate(lu), exp));
      return new AggregateUnit(map);
    }
  }

  public AggregateUnit parseAsAggregateUnit(String symbol) {
    String s = toKeyboardChars(symbol);
    return this.parseUnitRecursive(s, new AtomicInteger(0));
  }

  private AggregateUnit parseUnitRecursive(String s, AtomicInteger i) {
    boolean negative = false;
    char[] chars = s.toCharArray();
    StringBuilder b = new StringBuilder();
    AggregateUnit aggregateUnit = AggregateUnit.empty;
    for (int j = i.get(); i.get() < chars.length; j = i.incrementAndGet()) {
      if (chars[j] == '(') {
        i.incrementAndGet();
        AggregateUnit subUnit = parseUnitRecursive(s, i);
        double exp = 1;

        if (i.get() < chars.length) {
          StringBuilder subB = new StringBuilder();
          for (int jj = i.incrementAndGet();
              i.get() < chars.length && "0123456789+-".contains("" + chars[jj]);
              jj = i.incrementAndGet()) {
            subB.append(chars[jj]);
          }
          if (i.get() < chars.length) {
            i.decrementAndGet();
          }
          if (!subB.isEmpty()) {
            exp = Double.parseDouble(subB.toString());
          }
        }

        if (negative) {
          exp *= -1;
        }

        aggregateUnit =
            new AggregateUnit(
                aggregateUnit, SmallFraction.ONE, subUnit, SmallFraction.approximate(exp));
      } else if (chars[j] == ')') {
        aggregateUnit = parseUnitExponent(negative, b, aggregateUnit);
        break;
      } else if (chars[j] == '/' || chars[j] == '*') {
        aggregateUnit = parseUnitExponent(negative, b, aggregateUnit);

        b = new StringBuilder();
        negative = chars[j] == '/';
      } else {
        b.append(chars[j]);

        if (j == chars.length - 1) {
          aggregateUnit = parseUnitExponent(negative, b, aggregateUnit);
        }
      }
    }

    return aggregateUnit;
  }

  private AggregateUnit parseUnitExponent(
      boolean negative, StringBuilder b, AggregateUnit aggregateUnit) {
    Matcher matcher = UNIT_PATTERN.matcher(b.toString());

    if (matcher.find()) {
      String name = matcher.group("name");
      String exponent = matcher.group("exponent");
      SmallFraction exp = SmallFraction.ONE;
      if (exponent != null && !exponent.isBlank()) {
        exp = SmallFraction.approximate(Double.parseDouble(exponent));
      }

      if (negative) {
        exp = SmallFraction.times(exp, -1);
      }

      LiteralUnit literalUnit = this.simpleSymbolMap().get(name);
      aggregateUnit = new AggregateUnit(aggregateUnit, SmallFraction.ONE, literalUnit, exp);
    }
    return aggregateUnit;
  }

  public QuantityValue parseQuantity(String qtyString) {
    Matcher matcher = QTY_PATTERN.matcher(qtyString);
    if (matcher.find()) {
      String valueString = matcher.group("value");
      String unitString = matcher.group("unit");
      Unit unit;
      if (unitString.isBlank()) {
        unit = D1Units.UNITLESS.u;
      } else {
        unit = this.exactMatch(unitString);
      }
      return QuantityValue.ofScaled(
          Double.parseDouble(String.join("", valueString.split(","))), unit);
    }

    return null;
  }

  /**
   * Parses a quantity from among the specified kinds. Kinds can be named (e.g. Temperature) or
   * identified by index code (e.g. H1). If no matching unit is found, the value will be returned
   * unitless.
   *
   * @param qtyString The quantity string.
   * @param kinds The allowed kinds, by name and/or index code.
   * @return The parsed quantity, unitless if no matching unit is found.
   */
  public QuantityValue parseQuantityOfKind(String qtyString, String... kinds) {
    return parseQuantity(qtyString, Arrays.asList(kinds));
  }

  /**
   * Parses a quantity from among the specified kinds, matching its unit as {@link
   * #parseUnitOfKind(String, Collection)} does. If no matching unit is found, the value will be
   * returned unitless.
   *
   * @param qtyString The quantity string.
   * @param kinds The allowed kinds, by name and/or index code, in order of preference.
   * @return The parsed quantity, unitless if no matching unit is found.
   */
  public QuantityValue parseQuantity(String qtyString, Collection<String> kinds) {
    Matcher matcher = QTY_PATTERN.matcher(qtyString);
    if (matcher.find()) {
      String valueString = matcher.group("value");
      String unitString = matcher.group("unit");
      Unit unit;
      if (unitString.isBlank()) {
        unit = D1Units.UNITLESS.u;
      } else {
        unit = parseUnitOfKind(unitString, kinds);
      }
      return QuantityValue.ofScaled(
          Double.parseDouble(String.join("", valueString.split(","))), unit);
    }

    return null;
  }

  /**
   * Parses a unit from among the specified kinds. See {@link #parseUnitOfKind(String, Collection)}.
   *
   * @param unitString The unit symbol.
   * @param kinds The allowed kinds, by name and/or index code, in order of preference.
   * @return The parsed unit, or UNITLESS if no matching unit is found.
   */
  public Unit parseUnitOfKind(String unitString, String... kinds) {
    return parseUnitOfKind(unitString, Arrays.asList(kinds));
  }

  /**
   * Symbol comparisons for kind-restricted parsing, strictest first. Because the candidates are
   * limited to the requested kinds, looser comparisons than exactMatch uses are safe as fallbacks.
   */
  private static final List<BiPredicate<String, String>> KIND_MATCH_TIERS =
      List.of(
          // Exact symbol, or its keyboard form (°C as degC, μg as ug).
          (in, sym) -> in.equals(sym) || in.equals(toKeyboardChars(sym)),
          // Degree marker optional: C or degC for °C.
          (in, sym) -> sansDegreeMarker(in).equals(sansDegreeMarker(toKeyboardChars(sym))),
          // Case-insensitive versions of the above.
          (in, sym) -> in.equalsIgnoreCase(sym) || in.equalsIgnoreCase(toKeyboardChars(sym)),
          (in, sym) ->
              sansDegreeMarker(in).equalsIgnoreCase(sansDegreeMarker(toKeyboardChars(sym))),
          // Qualifiers optional: lb for lbm or lbf, oz for ozf, oz for oz{Troy}.
          (in, sym) ->
              sansQualifiers(sansDegreeMarker(toKeyboardChars(in)))
                  .equalsIgnoreCase(sansQualifiers(sansDegreeMarker(toKeyboardChars(sym)))));

  private static final Pattern ANNOTATION = Pattern.compile("\\{[^}]*}");
  private static final Pattern MASS_FORCE_QUALIFIER =
      Pattern.compile("(?<![A-Za-z])([A-Za-z]{2,})[fm](?![A-Za-z])");

  private static String sansDegreeMarker(String symbol) {
    return symbol.replace("°", "").replace("deg", "");
  }

  private static String sansQualifiers(String symbol) {
    return MASS_FORCE_QUALIFIER.matcher(ANNOTATION.matcher(symbol).replaceAll("")).replaceAll("$1");
  }

  /**
   * Parses a unit from among the specified kinds. Kinds can be named (e.g. Temperature) or
   * identified by index code (e.g. H1). Matching is more permissive than exactMatch, since the
   * candidates are restricted: the degree marker is optional (C for °C), case is ignored when no
   * case-sensitive match exists, and mass/force qualifiers and annotations are optional (lb is lbm
   * for Mass, lbf for Force). Stricter matches always win.
   *
   * <p>Units QUDT associates with a requested kind are considered first, in the order the kinds are
   * given, so "lb" resolves to lbm for (Mass, Force) and lbf for (Force, Mass). Only if none match
   * are other units sharing a kind's dimension vector considered.
   *
   * @param unitString The unit symbol.
   * @param kinds The allowed kinds, by name and/or index code, in order of preference.
   * @return The parsed unit, or UNITLESS if no matching unit is found.
   */
  public Unit parseUnitOfKind(String unitString, Collection<String> kinds) {
    String input = unitString.strip();
    if (input.isEmpty()) {
      return D1Units.UNITLESS.u;
    }

    Set<LiteralUnit> tagged = new LinkedHashSet<>();
    for (String kind : kinds) {
      tagged.addAll(unitsOfKind(kind));
    }
    Set<DimensionVector> dvs =
        Arrays.stream(QuantityKinds.values())
            .map(qke -> qke.qk)
            .filter(qk -> kinds.stream().anyMatch(kind -> matchesKind(qk, kind)))
            .map(QuantityKind::dimensionVector)
            .collect(Collectors.toSet());
    List<LiteralUnit> untagged =
        units().filter(u -> dvs.contains(u.dv()) && !tagged.contains(u)).toList();

    for (Collection<LiteralUnit> candidates : List.of(tagged, untagged)) {
      for (BiPredicate<String, String> tier : KIND_MATCH_TIERS) {
        for (LiteralUnit u : candidates) {
          if (tier.test(input, u.symbol())) {
            return u;
          }
        }
      }
    }
    return D1Units.UNITLESS.u;
  }

  private static boolean matchesKind(QuantityKind qk, String kind) {
    return qk.label().equalsIgnoreCase(kind)
        || qk.dimensionVector().indexCode().equalsIgnoreCase(kind);
  }

  /**
   * Lists the units, predefined and runtime-registered, associated with any of the specified kinds.
   * Kinds can be named (e.g. Mass, case-insensitive) or identified by dimension vector index code
   * (e.g. M1). Matching uses each unit's own quantity kinds (QUDT's hasQuantityKind), so units that
   * merely share a dimension vector with a kind are not included, nor are units with no kinds.
   *
   * @param kinds The kinds, by name and/or index code.
   * @return The matching units, each listed once; empty if none match.
   */
  public List<LiteralUnit> unitsOfKind(String... kinds) {
    return this.units()
        .filter(
            u ->
                u.quantityKinds() != null
                    && Arrays.stream(u.quantityKinds())
                        .anyMatch(qk -> Arrays.stream(kinds).anyMatch(k -> matchesKind(qk, k))))
        .distinct()
        .toList();
  }

  public void registerUnit(LiteralUnit unit) {
    this.runtimeUnits.computeIfAbsent(
        unit.dv().indexCode(),
        k -> {
          ConcurrentLinkedQueue<LiteralUnit> q = new ConcurrentLinkedQueue<>();
          q.add(unit);
          return q;
        });
    String sym = toKeyboardChars(unit.symbol());
    this.symbolMap.computeIfAbsent(
        sym,
        k -> {
          ConcurrentLinkedQueue<LiteralUnit> q = new ConcurrentLinkedQueue<>();
          q.add(unit);
          return q;
        });
  }

  public Optional<LiteralUnit> unitByUri(String uri) {
    return units().filter(u -> uri.equals(u.uri())).findAny();
  }
}
