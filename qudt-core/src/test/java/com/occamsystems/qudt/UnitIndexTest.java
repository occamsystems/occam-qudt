package com.occamsystems.qudt;

import com.occamsystems.qudt.predefined.units.A1Units;
import com.occamsystems.qudt.predefined.units.D1Units;
import com.occamsystems.qudt.predefined.units.H1Units;
import com.occamsystems.qudt.predefined.units.L1M1T_2Units;
import com.occamsystems.qudt.predefined.units.L1M1Units;
import com.occamsystems.qudt.predefined.units.L1T_1Units;
import com.occamsystems.qudt.predefined.units.L1T_2Units;
import com.occamsystems.qudt.predefined.units.L1Units;
import com.occamsystems.qudt.predefined.units.L2M1T_2Units;
import com.occamsystems.qudt.predefined.units.L2T_2Units;
import com.occamsystems.qudt.predefined.units.L3Units;
import com.occamsystems.qudt.predefined.units.L5Units;
import com.occamsystems.qudt.predefined.units.L6Units;
import com.occamsystems.qudt.predefined.units.M1H_1T_3Units;
import com.occamsystems.qudt.predefined.units.M1Units;
import com.occamsystems.qudt.predefined.units.T1Units;
import com.occamsystems.qudt.predefined.units.T_1Units;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Copyright (c) 2024-2026 Occam Systems, Inc. */
class UnitIndexTest {

  @Test
  void simpleUnits() {
    UnitIndex unitIndex = new UnitIndex();
    List<LiteralUnit> literalUnits = unitIndex.simpleUnits();

    Assertions.assertTrue(literalUnits.contains(L1Units.M.u));
    Assertions.assertTrue(literalUnits.contains(L1Units.KiloM.u));
    Assertions.assertTrue(literalUnits.contains(L3Units.L.u));
    Assertions.assertFalse(literalUnits.contains(L3Units.CentiM3.u));
    Assertions.assertTrue(literalUnits.contains(T_1Units.HZ.u));
    Assertions.assertFalse(literalUnits.contains(T_1Units.PER_SEC.u));
    Assertions.assertTrue(literalUnits.contains(L1Units.YD.u));
  }

  @Test
  void bestPredefinedMatch() {
    UnitIndex unitIndex = new UnitIndex();
    Assertions.assertEquals(L3Units.DeciM3.u, unitIndex.bestPredefinedMatch(L3Units.DeciM3.u));
    Assertions.assertEquals(
        L3Units.L.u, unitIndex.bestPredefinedMatch(new AggregateUnit(L1Units.DeciM.u, 3)));
    Assertions.assertEquals(
        L3Units.L.u,
        unitIndex.bestPredefinedMatch(new AggregateUnit(L1Units.M.u, 2, L1Units.MilliM.u, 1)));
    Assertions.assertEquals(
        L1Units.DeciM.u,
        unitIndex.bestPredefinedMatch(new AggregateUnit(L3Units.L.u, new SmallFraction(1, 3))));
  }

  @Test
  void simpleSymbolMap() {
    UnitIndex unitIndex = new UnitIndex();
    Map<String, LiteralUnit> map = unitIndex.simpleSymbolMap();

    Assertions.assertEquals(L1Units.MicroM.u, map.get("um"));
    Assertions.assertEquals(H1Units.DEG_C.u, map.get("degC"));
  }

  @Test
  void predefinedSymbol() {
    UnitIndex unitIndex = new UnitIndex();
    Assertions.assertEquals(L3Units.L.u, unitIndex.predefinedUnitBySymbol("L"));
    Assertions.assertEquals(L1Units.M.u, unitIndex.predefinedUnitBySymbol("m"));
    Assertions.assertEquals(L1M1Units.GM_MilliM.u, unitIndex.predefinedUnitBySymbol("g*mm"));
    Assertions.assertEquals(L1M1T_2Units.J_PER_M.u, unitIndex.predefinedUnitBySymbol("J/m"));
  }

  @Test
  void parse() {
    UnitIndex unitIndex = new UnitIndex();
    Assertions.assertTrue(L3Units.L.u.equivalent(unitIndex.parseAsAggregateUnit("L")));
    Assertions.assertTrue(L1Units.M.u.equivalent(unitIndex.parseAsAggregateUnit("m")));
    Assertions.assertTrue(L1M1Units.GM_MilliM.u.equivalent(unitIndex.parseAsAggregateUnit("g*mm")));
    AggregateUnit kgms_2 = unitIndex.parseAsAggregateUnit("kg*m/s2");
    Assertions.assertTrue(L1M1T_2Units.J_PER_M.u.equivalent(kgms_2));
    String symbol = kgms_2.symbol();
    Assertions.assertTrue(symbol.contains("s⁻²"));
    Assertions.assertTrue(symbol.contains("kg"));
    Assertions.assertTrue(symbol.contains("m"));
  }

  @Test
  void parseQuantity() {
    UnitIndex unitIndex = new UnitIndex();
    QuantityValue quantityValue = unitIndex.parseQuantity("18.3 kN");
    Assertions.assertEquals(L1M1T_2Units.KiloN.u, quantityValue.unit);
    Assertions.assertEquals(18.3, quantityValue.value());
    Assertions.assertEquals(18300, quantityValue.unscaled);

    quantityValue = unitIndex.parseQuantity("3e5mL/mol/K");
    AggregateUnit builtUnit =
        new AggregateUnit(
            Map.of(
                L3Units.MilliL.u,
                SmallFraction.ONE,
                A1Units.MOL.u,
                SmallFraction.NEG_ONE,
                H1Units.K.u,
                SmallFraction.NEG_ONE));

    Assertions.assertEquals(builtUnit, quantityValue.unit);
    Assertions.assertEquals(3e5, quantityValue.value());
    Assertions.assertEquals(0.3, quantityValue.unscaled);

    QuantityValue neg70m3 = unitIndex.parseQuantity("-70 m3");
    Assertions.assertEquals(-70, neg70m3.value());
    Assertions.assertEquals(L3Units.M3.u, neg70m3.unit());

    QuantityValue perSec = unitIndex.parseQuantity("10/s");
    Assertions.assertEquals(10, perSec.value());
    Assertions.assertEquals(T_1Units.PER_SEC.u, perSec.unit());

    QuantityValue hour = unitIndex.parseQuantity("10 h");
    Assertions.assertEquals(10, hour.value());
    Assertions.assertEquals(T1Units.HR.u, hour.unit());

    QuantityValue withComma = unitIndex.parseQuantity("7,500 g");
    Assertions.assertEquals(7500, withComma.value());
    Assertions.assertEquals(M1Units.GM.u, withComma.unit());

    QuantityValue liters = unitIndex.parseQuantity("3 L");
    Assertions.assertEquals(L3Units.L.u, liters.unit());
  }

  @Test
  void simplifyUnit() {
    UnitIndex index = new UnitIndex();
    AggregateUnit aggM10 = new AggregateUnit(L5Units.M5.u, 2);
    LiteralUnit litM10 = index.demandExactLiteral(aggM10, "http://occamsystems.com/test#");
    Assertions.assertEquals("m¹⁰", litM10.symbol());
    LiteralUnit m10 = index.demandExactLiteral("m10", "http://occamsystems.com/test#");
    Assertions.assertEquals(m10, litM10);
  }

  @Test
  void findSeconds() {
    UnitIndex index = new UnitIndex();
    AggregateUnit aggregateUnit = new AggregateUnit(L1Units.M.u, 1, L1T_1Units.M_PER_SEC.u, -1);
    LiteralUnit literalUnit =
        index.demandExactLiteral(aggregateUnit, "http://occamsytems.com/test#");
    Assertions.assertEquals(T1Units.SEC.u, literalUnit);
  }

  @Test
  void evaluateDemandLiteralPerformance() {
    UnitIndex index = new UnitIndex();
    long l = Double.doubleToLongBits(Math.random());
    List<LiteralUnit> literalUnits = index.units().toList();
    LiteralUnit[] l1 = new LiteralUnit[29];
    for (int i = 0; i < 29; i++) {
      l1[i] = literalUnits.get(i);
    }
    LiteralUnit[] l2 = new LiteralUnit[31];
    for (int i = 0; i < 31; i++) {
      l2[i] = literalUnits.get(i + 29);
    }

    AggregateUnit[] rawAggs = new AggregateUnit[8192];

    Instant now = Instant.now();

    for (int i = 0; i < 8192; i++) {
      int li = 4 * (i % 16);
      int l1Exp = (int) (((l >> li) & 3) + 1);
      int l2Exp = (int) (((l >> li + 2) & 3) + 1);
      rawAggs[i] = new AggregateUnit(l1[i % 29], l1Exp, l2[i % 31], l2Exp);
    }

    long time = Instant.now().toEpochMilli() - now.toEpochMilli();
    System.out.println("Created 8192 aggregate pairs in " + time + "ms");

    LiteralUnit[] finals = new LiteralUnit[8192];
    index.simpleUnits();

    now = Instant.now();
    Assertions.assertDoesNotThrow(
        () -> {
          for (int i = 0; i < 8192; i++) {
            finals[i] = index.demandExactLiteral(rawAggs[i], "http://occamsystems.com/test#");
          }
        });
    time = Instant.now().toEpochMilli() - now.toEpochMilli();
    System.out.println("Found exact literals for 8192 random aggregate pairs in " + time + "ms");
    System.out.println((int) (((double) time) / 8.192) + "us per literal");
  }

  @Test
  void degCParse() {
    UnitIndex index = new UnitIndex();
    QuantityValue quantityValue = index.parseQuantity("10 °C");
    Assertions.assertEquals(10, quantityValue.value());
    Assertions.assertEquals(H1Units.DEG_C.u, quantityValue.unit());
  }

  @Test
  void parentheticalUnits() {
    UnitIndex index = new UnitIndex();
    AggregateUnit aggregateUnit = index.parseAsAggregateUnit("W/(m²·K)");
    Assertions.assertTrue(M1H_1T_3Units.W_PER_M2_K.u.equivalent(aggregateUnit));
    AggregateUnit aggregateUnit2 = index.parseAsAggregateUnit("(m2)3");
    Assertions.assertTrue(L6Units.M6.u.equivalent(aggregateUnit2));
    AggregateUnit aggregateUnit3 = index.parseAsAggregateUnit("(m/s)2");
    Assertions.assertTrue(L2T_2Units.M2_PER_SEC2.u.equivalent(aggregateUnit3));
    AggregateUnit aggregateUnit4 = index.parseAsAggregateUnit("(m/s)2/m");
    Assertions.assertTrue(L1T_2Units.M_PER_SEC2.u.equivalent(aggregateUnit4));
  }

  @Test
  void parseUnitOfKind() {
    UnitIndex index = new UnitIndex();
    Unit unit = index.exactMatch("C");
    Assertions.assertNotEquals(H1Units.DEG_C.u, unit);
    unit = index.exactMatch("degC");
    Assertions.assertEquals(H1Units.DEG_C.u, unit);

    unit = index.parseUnitOfKind("C", "H1");
    Assertions.assertEquals(H1Units.DEG_C.u, unit);
    unit = index.parseUnitOfKind("C", "Temperature");
    Assertions.assertEquals(H1Units.DEG_C.u, unit);
    unit = index.parseUnitOfKind("C", "temperature");
    Assertions.assertEquals(H1Units.DEG_C.u, unit);
  }

  @Test
  void unitsOfKindByName() {
    UnitIndex index = new UnitIndex();
    List<LiteralUnit> mass = index.unitsOfKind("Mass");
    Assertions.assertTrue(mass.contains(M1Units.KiloGM.u));
    Assertions.assertTrue(mass.contains(M1Units.GM.u));
    Assertions.assertTrue(mass.contains(M1Units.LB.u));
    // Same dimension vector, but not tagged as Mass.
    Assertions.assertFalse(mass.contains(M1Units.Da.u));
    Assertions.assertEquals(mass, index.unitsOfKind("mass"));
    Assertions.assertTrue(mass.stream().allMatch(u -> u.dv().equals(M1Units.KiloGM.u.dv())));
  }

  @Test
  void unitsOfKindDistinguishesKindsSharingDimensionVector() {
    UnitIndex index = new UnitIndex();
    List<LiteralUnit> energy = index.unitsOfKind("Energy");
    List<LiteralUnit> torque = index.unitsOfKind("Torque");
    Assertions.assertTrue(energy.contains(L2M1T_2Units.J.u));
    Assertions.assertFalse(energy.contains(L2M1T_2Units.N_M.u));
    Assertions.assertTrue(torque.contains(L2M1T_2Units.N_M.u));
    Assertions.assertFalse(torque.contains(L2M1T_2Units.J.u));
  }

  @Test
  void unitsOfKindByIndexCodeAndMultipleKinds() {
    UnitIndex index = new UnitIndex();
    List<LiteralUnit> m1 = index.unitsOfKind("M1");
    Assertions.assertTrue(m1.contains(M1Units.KiloGM.u));
    Assertions.assertTrue(m1.contains(M1Units.Da.u));

    List<LiteralUnit> both = index.unitsOfKind("Mass", "Temperature");
    Assertions.assertTrue(both.contains(M1Units.KiloGM.u));
    Assertions.assertTrue(both.contains(H1Units.DEG_C.u));
    Assertions.assertEquals(both.size(), both.stream().distinct().count());
  }

  @Test
  void unitsOfKindNoMatch() {
    UnitIndex index = new UnitIndex();
    Assertions.assertTrue(index.unitsOfKind("NotAKind").isEmpty());
    Assertions.assertTrue(index.unitsOfKind().isEmpty());
  }

  @Test
  void parseUnitOfKindTemperatureDegreeOptional() {
    UnitIndex index = new UnitIndex();
    for (String s : List.of("C", "c", "degC", "°C", " C ")) {
      Assertions.assertEquals(H1Units.DEG_C.u, index.parseUnitOfKind(s, "Temperature"), s);
    }
    Assertions.assertEquals(H1Units.DEG_F.u, index.parseUnitOfKind("F", "Temperature"));
    Assertions.assertEquals(H1Units.K.u, index.parseUnitOfKind("K", "Temperature"));
  }

  @Test
  void parseUnitOfKindPoundsByKind() {
    UnitIndex index = new UnitIndex();
    Assertions.assertEquals(M1Units.LB.u, index.parseUnitOfKind("lb", "Mass"));
    Assertions.assertEquals(L1M1T_2Units.LB_F.u, index.parseUnitOfKind("lb", "Force"));
    // Kind order sets preference when both kinds could match.
    Assertions.assertEquals(M1Units.LB.u, index.parseUnitOfKind("lb", "Mass", "Force"));
    Assertions.assertEquals(L1M1T_2Units.LB_F.u, index.parseUnitOfKind("lb", "Force", "Mass"));
    // An explicit qualifier wins over kind order.
    Assertions.assertEquals(L1M1T_2Units.LB_F.u, index.parseUnitOfKind("lbf", "Mass", "Force"));
    Assertions.assertEquals(M1Units.OZ.u, index.parseUnitOfKind("oz", "Mass"));
    Assertions.assertEquals(L1M1T_2Units.OZ_F.u, index.parseUnitOfKind("oz", "Force"));
  }

  @Test
  void parseUnitOfKindQualifiersInCompoundSymbols() {
    UnitIndex index = new UnitIndex();
    Assertions.assertEquals(L2M1T_2Units.LB_F_FT.u, index.parseUnitOfKind("lb·ft", "Torque"));
    Assertions.assertEquals(L2M1T_2Units.FT_LB_F.u, index.parseUnitOfKind("ft*lb", "Torque"));
  }

  @Test
  void parseUnitOfKindPrefersCaseSensitiveMatch() {
    UnitIndex index = new UnitIndex();
    Assertions.assertEquals(M1Units.MilliGM.u, index.parseUnitOfKind("mg", "Mass"));
    Assertions.assertEquals(M1Units.MegaGM.u, index.parseUnitOfKind("Mg", "Mass"));
  }

  @Test
  void parseUnitOfKindNoMatch() {
    UnitIndex index = new UnitIndex();
    Assertions.assertEquals(D1Units.UNITLESS.u, index.parseUnitOfKind("lb", "Temperature"));
    Assertions.assertEquals(D1Units.UNITLESS.u, index.parseUnitOfKind("", "Mass"));
  }

  @Test
  void parseQuantityWithKindList() {
    UnitIndex index = new UnitIndex();
    QuantityValue force = index.parseQuantity("5 lb", List.of("Force"));
    Assertions.assertEquals(5, force.value());
    Assertions.assertEquals(L1M1T_2Units.LB_F.u, force.unit());

    QuantityValue temp = index.parseQuantity("1,000 C", List.of("Mass", "Temperature"));
    Assertions.assertEquals(1000, temp.value(), 1e-9);
    Assertions.assertEquals(H1Units.DEG_C.u, temp.unit());

    QuantityValue unitless = index.parseQuantity("7", List.of("Mass"));
    Assertions.assertEquals(D1Units.UNITLESS.u, unitless.unit());
  }
}
