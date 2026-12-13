package pt.rcmartins.antidle.game.saves

import org.scalajs.dom.window
import pt.rcmartins.antidle.game.BuildInfo
import pt.rcmartins.antidle.model.AllData
import scala.scalajs.js
import scala.util.Try
import zio.json._

object PlaytestCheckpoints {
  // Shared by builds on this origin. Playtest and regular colony slots remain build-scoped.
  private val Prefix = "antidle:playtest-checkpoint:v1:"

  final case class Snapshot(name: String, capturedAt: String, build: String, save: String)
  object Snapshot {
    implicit val codec: JsonCodec[Snapshot] = DeriveJsonCodec.gen[Snapshot]
  }

  def list(): Either[String, List[(String, Snapshot)]] =
    Try {
      val storage = window.localStorage
      (0 until storage.length).iterator
        .flatMap(index => Option(storage.key(index)))
        .filter(_.startsWith(Prefix))
        .flatMap(key =>
          Option(storage.getItem(key)).flatMap(_.fromJson[Snapshot].toOption).map(key -> _)
        )
        .toList
        .sortBy { case (_, snapshot) => snapshot.capturedAt }
        .reverse
    }.toEither.left.map(_ => "Could not read the playtest checkpoint library.")

  def capture(name: String, data: AllData): Either[String, Unit] = {
    val trimmed = name.trim
    if (trimmed.isEmpty || trimmed.length > 80) Left("Enter a name between 1 and 80 characters.")
    else
      Try {
        val date = new js.Date()
        val key = Prefix + date.toISOString() + ":" + js.Math.random().toString
        val snapshot =
          Snapshot(trimmed, date.toISOString(), BuildInfo.label, SaveLoad.saveString(data))
        window.localStorage.setItem(key, snapshot.toJson)
      }.toEither.left.map(_ => "Could not save the checkpoint. Local storage may be full.")
  }

  def remove(key: String): Either[String, Unit] =
    Try {
      require(key.startsWith(Prefix))
      window.localStorage.removeItem(key)
    }.toEither.left.map(_ => "Could not delete the checkpoint.")

}
