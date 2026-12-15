package com.taskmind.api.config;

import java.time.Instant;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.ext.javatime.deser.InstantDeserializer;

/**
 * Instantes só em texto ISO-8601. O padrão do Jackson também aceita números (segundos desde 1970) e texto vazio: um
 * prazo errado seria gravado, ou a alteração ignorada, com resposta de sucesso.
 */
class IsoInstantDeserializer extends StdDeserializer<Instant> {

    IsoInstantDeserializer() {
        super(Instant.class);
    }

    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) {
        JsonToken token = parser.currentToken();
        // todo instante ISO-8601 tem hora e minuto; um número em texto, não
        if (token.isNumeric() || token == JsonToken.VALUE_STRING && parser.getString().indexOf(':') < 0) {
            return (Instant) context.handleWeirdStringValue(Instant.class, parser.getString(), "esperado ISO-8601");
        }
        return InstantDeserializer.INSTANT.deserialize(parser, context);
    }
}
