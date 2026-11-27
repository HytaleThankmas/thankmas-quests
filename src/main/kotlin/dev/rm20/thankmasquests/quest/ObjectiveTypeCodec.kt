package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.ExtraInfo
import com.hypixel.hytale.codec.schema.SchemaContext
import com.hypixel.hytale.codec.schema.config.Schema
import com.hypixel.hytale.codec.schema.config.StringSchema
import com.hypixel.hytale.codec.util.RawJsonReader
import org.bson.BsonString
import org.bson.BsonValue
import java.io.IOException

object ObjectiveTypeCodec : Codec<ObjectiveType> {

    private val ENUM_KEYS = arrayOf("Location", "Speak_Npc", "Interact", "Kill", "Gather", "Custom")

    override fun decode(bsonValue: BsonValue, extraInfo: ExtraInfo?): ObjectiveType {
        val str = Codec.STRING.decode(bsonValue, extraInfo) ?: return ObjectiveType.LOCATION
        return ObjectiveType.fromString(str)
    }

    override fun encode(value: ObjectiveType, extraInfo: ExtraInfo?): BsonValue {
        return BsonString(
            when (value) {
                ObjectiveType.LOCATION -> "Location"
                ObjectiveType.SPEAK_NPC -> "Speak_Npc"
                ObjectiveType.INTERACT -> "Interact"
                ObjectiveType.KILL -> "Kill"
                ObjectiveType.GATHER -> "Gather"
                ObjectiveType.CUSTOM -> "Custom"
            }
        )
    }

    @Throws(IOException::class)
    override fun decodeJson(reader: RawJsonReader, extraInfo: ExtraInfo?): ObjectiveType {
        val str = Codec.STRING.decodeJson(reader, extraInfo) ?: return ObjectiveType.LOCATION
        return ObjectiveType.fromString(str)
    }

    override fun toSchema(context: SchemaContext): Schema {
        return toSchema(context, null)
    }

    override fun toSchema(context: SchemaContext, def: ObjectiveType?): Schema {
        val enumSchema = StringSchema()
        enumSchema.title = "ObjectiveType"
        enumSchema.setEnum(ENUM_KEYS)
        enumSchema.getHytale(true)?.type = "Enum"
        if (def != null) {
            enumSchema.default = when (def) {
                ObjectiveType.LOCATION -> "Location"
                ObjectiveType.SPEAK_NPC -> "Speak_Npc"
                ObjectiveType.INTERACT -> "Interact"
                ObjectiveType.KILL -> "Kill"
                ObjectiveType.GATHER -> "Gather"
                ObjectiveType.CUSTOM -> "Custom"
            }
        }
        return enumSchema
    }
}
