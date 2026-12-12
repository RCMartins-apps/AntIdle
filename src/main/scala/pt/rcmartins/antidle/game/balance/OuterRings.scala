package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.Constants.u
import ExplorationBalance._
import zio.json._

object OuterRings {
  val resources = List("sugar", "protein", "water", "resin")
  @jsonNoExtraFields
  case class Rule(
      ring: Int,
      count: Int,
      weights: Map[String, Int],
      guaranteed: List[String],
      minKnowledge: Int,
      maxKnowledge: Int,
      minDeposit: Int,
      maxDeposit: Int
  )

  object Rule { implicit val codec: JsonCodec[Rule] = DeriveJsonCodec.gen[Rule] }
  @jsonNoExtraFields
  case class Settings(seed: Int, rings: List[Rule])

  object Settings { implicit val codec: JsonCodec[Settings] = DeriveJsonCodec.gen[Settings] }
  @jsonNoExtraFields
  case class Tile(q: Int, r: Int, resource: String, knowledge: Int, deposit: Int) {
    def id: String = s"generated-${q + 20}-${r + 20}"
  }

  object Tile { implicit val codec: JsonCodec[Tile] = DeriveJsonCodec.gen[Tile] }

  def generate(base: Definition, settings: Settings): Either[String, List[Tile]] = {
    val occupied = base.hexes.map(h => (h.q, h.r)).toSet
    val rings = settings.rings
    if (
      rings.map(_.ring).distinct.size != rings.size || rings.exists(r => r.ring < 2 || r.ring > 20)
    )
      Left("Choose unique outer rings from 2 to 20.")
    else
      rings.foldLeft[Either[String, List[Tile]]](Right(Nil)) { (result, r) =>
        result.flatMap { previous =>
          val n = r.ring
          val free = for {
            q <- -n to n
            a <- -n to n if List(q.abs, a.abs, (q + a).abs).max == n && !occupied((q, a))
          } yield (q, a)
          val weights = resources.map(k => k -> r.weights.getOrElse(k, 0))
          val total = weights.map(_._2).sum
          def valid(lo: Int, hi: Int) = lo >= 1 && hi >= lo && hi <= MaxAmount / u
          if (r.count < 1 || r.count > free.size)
            Left(
              s"Ring $n has ${free.size} free coordinates. Choose a positive count within that limit."
            )
          else if (
            r.weights.keys.exists(k => !resources.contains(k)) || weights
              .exists(p => p._2 < 0 || p._2 > 1000) || total <= 0
          )
            Left(s"Ring $n needs at least one positive resource weight (0–1000).")
          else if (
            r.guaranteed.size > r.count || r.guaranteed.exists(k => r.weights.getOrElse(k, 0) <= 0)
          )
            Left(s"Ring $n cannot guarantee those resources. Check weights and site count.")
          else if (!valid(r.minKnowledge, r.maxKnowledge) || !valid(r.minDeposit, r.maxDeposit))
            Left(s"Ring $n needs positive, ordered Knowledge and deposit bounds.")
          else {
            val rng = new scala.util.Random(settings.seed.toLong * 31 + n)
            def sample(lo: Int, hi: Int) = lo + rng.nextInt(hi - lo + 1)
            val tiles =
              rng.shuffle(free.toList).take(r.count).zipWithIndex.map { case ((q, a), index) =>
                val resource = r.guaranteed.lift(index).getOrElse {
                  val roll = rng.nextInt(total)
                  weights
                    .scanLeft("" -> 0) { case ((_, sum), (k, w)) => k -> (sum + w) }
                    .find(_._2 > roll)
                    .get
                    ._1
                }
                Tile(
                  q,
                  a,
                  resource,
                  sample(r.minKnowledge, r.maxKnowledge),
                  sample(r.minDeposit, r.maxDeposit)
                )
              }
            Right(previous ++ tiles)
          }
        }
      }
  }

  def applyTo(base: Definition, tiles: List[Tile]): Definition = {
    if (tiles.isEmpty) return base
    require(tiles.size <= 1254 && tiles.distinctBy(_.id).size == tiles.size)
    val original = tiles.map { t =>
      val h = Hex(t.id, t.q, t.r, List(t.id), beyondWoodland = true)
      require(
        resources.contains(
          t.resource
        ) && t.q.abs <= 20 && t.r.abs <= 20 && h.site.distance >= 2 && h.site.distance <= 20 &&
          t.knowledge >= 1 && t.knowledge <= MaxAmount / u && t.deposit >= 1 && t.deposit <= MaxAmount / u
      )
      h
    }
    // A later authored site wins its position. Move only the conflicting
    // saved tile, keeping the original ID for parties, surveys and deposits.
    val authored = base.hexes.map(h => (h.q, h.r)).toSet
    val used = authored ++ tiles.map(t => (t.q, t.r))
    val free = (for {
      q <- -20 to 20
      r <- -20 to 20
      if !used((q, r)) && (q + r).abs <= 20 && List(q.abs, r.abs, (q + r).abs).max >= 2
    } yield (q, r)).toList
    var remaining = free
    val hexes = original.map { h =>
      if (!authored((h.q, h.r))) h
      else {
        val (q, r) = remaining.minBy { case (x, y) =>
          List((x - h.q).abs, (y - h.r).abs, (x + y - h.q - h.r).abs).max
        }
        remaining = remaining.filterNot(_ == (q, r))
        h.copy(q = q, r = r)
      }
    }
    base.copy(
      layout = base.hexes ++ hexes,
      sites = base.sites ++ tiles.map(t => t.id -> Site(Some(180), t.knowledge * u)),
      routes = base.routes ++ tiles.map(t =>
        t.id -> Route(
          t.deposit * u,
          90,
          Some(RouteCargo(t.resource, 10 * u)),
          Some(5),
          Some(0),
          Some(10L)
        )
      )
    )
  }

}
