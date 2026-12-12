package pt.rcmartins.antidle.game.balance

import java.nio.charset.StandardCharsets.UTF_8
import zio.json._
import zio.json.ast.Json

/** Fingerprint the decoded Workshop catalogs currently used by the engine. */
object BalanceIdentity {
  def current: String =
    fingerprint(
      UpgradeBalance.definitions.map { case (upgrade, definition) =>
        upgrade.name -> definition
      },
      ChamberPricing.prices,
      ColonyBase.current,
      ExplorationBalance.current,
      PopulationBalance.current
    )

  private[balance] def fingerprint(
      upgrades: Map[String, UpgradeDefinition],
      chambers: Map[String, ChamberPricing.Definition],
      colonyBase: ColonyBase.Definition,
      exploration: ExplorationBalance.Definition,
      population: Map[String, PopulationBalance.Caste]
  ): String = {
    val catalog = Json.Obj(
      "upgrades" -> upgrades.toJsonAST.toOption.get,
      "chambers" -> chambers.toJsonAST.toOption.get,
      "colonyBase" -> colonyBase.toJsonAST.toOption.get,
      "exploration" -> exploration.toJsonAST.toOption.get,
      "lineage" -> LineageBalance.current.toJsonAST.toOption.get,
      "population" -> population.toJsonAST.toOption.get
    )
    val bytes = canonical(catalog).toJson.getBytes(UTF_8)
    // FNV-1a uses the same fixed-width arithmetic in the browser and Node.
    val hash = bytes.foldLeft(0xcbf29ce484222325L) { (value, byte) =>
      (value ^ (byte & 0xff).toLong) * 0x100000001b3L
    }
    val hex = java.lang.Long.toHexString(hash)
    ("0" * (16 - hex.length)) + hex
  }

  private def canonical(json: Json): Json = json match {
    case Json.Obj(fields) =>
      Json.Obj(fields.sortBy(_._1).map { case (key, value) => key -> canonical(value) })
    case Json.Arr(values) => Json.Arr(values.map(canonical))
    case scalar           => scalar
  }

}
