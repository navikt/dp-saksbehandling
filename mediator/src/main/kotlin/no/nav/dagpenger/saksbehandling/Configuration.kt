package no.nav.dagpenger.saksbehandling

import com.natpryce.konfig.ConfigurationMap
import com.natpryce.konfig.ConfigurationProperties
import com.natpryce.konfig.EnvironmentVariables
import com.natpryce.konfig.Key
import com.natpryce.konfig.overriding
import com.natpryce.konfig.stringType
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.dagpenger.oauth2.CachedOauth2Client
import no.nav.dagpenger.oauth2.OAuth2Config
import no.nav.dagpenger.saksbehandling.jwt.ApplicationCallParser
import no.nav.dagpenger.saksbehandling.streams.kafka.KafkaConfiguration
import java.time.Duration

private val logger = KotlinLogging.logger { }

object Configuration {
    const val APP_NAME = "dp-saksbehandling"

    private val defaultProperties =
        ConfigurationMap(
            mapOf(
                "RAPID_APP_NAME" to APP_NAME,
                "KAFKA_CONSUMER_GROUP_ID" to "dp-saksbehandling-v1",
                "KAFKA_RAPID_TOPIC" to "teamdagpenger.rapid.v1",
                "KAFKA_EXTRA_TOPIC" to "tilbake.privat-tilbakekreving-dagpenger",
                "KAFKA_RESET_POLICY" to "LATEST",
                "KAFKA_MAX_RECORDS" to "100",
                "GRUPPE_EGNE_ANSATTE" to "EgneAnsatteADGruppe",
                "GRUPPE_SAKSBEHANDLER" to "SaksbehandlerADGruppe",
                "GRUPPE_LES" to "LesADGruppe",
                "GRUPPE_BESLUTTER" to "BeslutterADGruppe",
                "GRUPPE_FORTROLIG" to "FortroligADGruppe",
                "GRUPPE_STRENGT_FORTROLIG_UTLAND" to "StrengtFortroligUtlandADGruppe",
                "GRUPPE_STRENGT_FORTROLIG" to "StrengtFortroligADGruppe",
                "DP_MOTTAK_API_URL" to "http://dp-mottak",
                "DP_MOTTAK_API_SCOPE" to "api://dev-gcp.teamdagpenger.dp-mottak/.default",
                "DP_BEHANDLING_API_SCOPE" to "api://dev-gcp.teamdagpenger.dp-behandling/.default",
                "DP_BEHANDLING_API_URL" to "http://dp-behandling",
                "NORG2_API_URL" to "http://norg2.org/norg2",
                "SKJERMING_API_URL" to "http://skjermede-personer-pip.nom/skjermet",
                "SKJERMING_API_SCOPE" to "api://dev-gcp.nom.skjermede-personer-pip/.default",
                "SKJERMING_TOPIC" to "nom.skjermede-personer-status-v1",
                "LEESAH_TOPIC" to "pdl.leesah-v1",
                "PDL_AKTOR_TOPIC" to "pdl.aktor-v2",
                "PDL_API_SCOPE" to "api://dev-fss.pdl.pdl-api/.default",
                "PDL_API_URL" to "https://pdl-api.dev-fss-pub.nais.io:",
                "DP_MELDEKORT_API_URL" to
                    "http://dp-meldekort/har-bruker-meldekort-med-endret-meldesyklus-i-arena",
                "DP_MELDEKORT_API_SCOPE" to "api://dev-gcp.teamdagpenger.dp-meldekort/.default",
            ),
        )
    val properties =
        ConfigurationProperties.systemProperties() overriding EnvironmentVariables() overriding defaultProperties

    val config: Map<String, String> =
        properties.list().reversed().fold(emptyMap()) { map, pair ->
            map + pair.second
        }

    val msGraphBaseUrl: String = "https://graph.microsoft.com"
    val norg2BaseUrl: String = properties[Key("NORG2_API_URL", stringType)]

    val dpMottakApiUrl: String = properties[Key("DP_MOTTAK_API_URL", stringType)]
    val dpMottakApiScope: String = properties[Key("DP_MOTTAK_API_SCOPE", stringType)]

    val journalpostTokenProvider = { clientCredentialsTokenProvider(dpMottakApiScope) }

    val safUrl: String by lazy {
        properties[Key("SAF_URL", stringType)]
    }
    val safTokenProvider: (String) -> String by lazy {
        val safScope = properties[Key("SAF_SCOPE", stringType)]

        { token: String ->
            val accessToken = azureAdClient.onBehalfOf(token, safScope).access_token
            requireNotNull(accessToken) { "Failed to get saf access token" }
            accessToken
        }
    }

    val skjermingApiUrl: String = properties[Key("SKJERMING_API_URL", stringType)]
    val skjermingApiScope: String = properties[Key("SKJERMING_API_SCOPE", stringType)]
    val skjermingPersonStatusTopic: String = properties[Key("SKJERMING_TOPIC", stringType)]
    val leesahTopic: String = properties[Key("LEESAH_TOPIC", stringType)]
    val pdlAktorTopic: String = properties[Key("PDL_AKTOR_TOPIC", stringType)]
    val skjermingTokenProvider = { clientCredentialsTokenProvider(skjermingApiScope) }

    val dpMeldekortApiUrl: String = properties[Key("DP_MELDEKORT_API_URL", stringType)]
    val dpMeldekortApiScope: String = properties[Key("DP_MELDEKORT_API_SCOPE", stringType)]
    val dpMeldekortTokenProvider = { clientCredentialsTokenProvider(dpMeldekortApiScope) }

    private val clientCredentialsTokenProvider = { scope: String ->
        azureAdClient.clientCredentials(scope).access_token
            ?: throw RuntimeException("Failed to get access token")
    }

    val dpMeldingOmVedtakScope by lazy { properties[Key("DP_MELDING_OM_VEDTAK_API_SCOPE", stringType)] }
    val pdlUrl: String = properties[Key("PDL_API_URL", stringType)]
    val pdlApiScope: String = properties[Key("PDL_API_SCOPE", stringType)]
    val pdlTokenProvider = { clientCredentialsTokenProvider(pdlApiScope) }
    val meldingOmVedtakMaskinTokenProvider = { clientCredentialsTokenProvider(dpMeldingOmVedtakScope) }

    val saksbehandlerADGruppe by lazy { properties[Key("GRUPPE_SAKSBEHANDLER", stringType)] }
    val lesADgruppe by lazy { properties[Key("GRUPPE_LES", stringType)] }
    val beslutterADGruppe by lazy { properties[Key("GRUPPE_BESLUTTER", stringType)] }
    val egneAnsatteADGruppe by lazy { properties[Key("GRUPPE_EGNE_ANSATTE", stringType)] }
    val strengtFortroligADGruppe by lazy { properties[Key("GRUPPE_STRENGT_FORTROLIG", stringType)] }
    val strengtFortroligUtlandADGruppe by lazy { properties[Key("GRUPPE_STRENGT_FORTROLIG_UTLAND", stringType)] }
    val fortroligADGruppe by lazy { properties[Key("GRUPPE_FORTROLIG", stringType)] }
    internal val tilgangMapper: TilgangMapper by lazy {
        TilgangMapper(
            saksbehandlerGruppe = saksbehandlerADGruppe,
            beslutteGruppe = beslutterADGruppe,
            egneAnsatteGruppe = egneAnsatteADGruppe,
            fortroligAdresseGruppe = fortroligADGruppe,
            strengtFortroligAdresseGruppe = strengtFortroligADGruppe,
            strengtFortroligAdresseUtlandGruppe = strengtFortroligUtlandADGruppe,
        )
    }
    val applicationCallParser: ApplicationCallParser by lazy { ApplicationCallParser(tilgangMapper) }

    val isDev by lazy {
        properties.getOrNull(Key("NAIS_CLUSTER_NAME", stringType))?.let { clusterName ->
            clusterName == "dev-gcp"
        } ?: false
    }

    val flywayLocations =
        if (isDev) {
            "db/migration/common,db/migration/dev"
        } else {
            "db/migration/common,db/migration/prod"
        }

    val utboksLevetidSendte: Duration by lazy {
        if (isDev) Duration.ofHours(1) else Duration.ofDays(7)
    }

    val azureAdClient: CachedOauth2Client by lazy {
        val azureAdConfig = OAuth2Config.AzureAd(properties)
        CachedOauth2Client(
            tokenEndpointUrl = azureAdConfig.tokenEndpointUrl,
            authType = azureAdConfig.clientSecret(),
        )
    }

    val dbBehandlingApiUrl by lazy { properties[Key("DP_BEHANDLING_API_URL", stringType)] }

    val dpBehandlingOboExchanger: (String) -> String by lazy {
        val scope = properties[Key("DP_BEHANDLING_API_SCOPE", stringType)]
        { token: String ->
            val accessToken = azureAdClient.onBehalfOf(token, scope).access_token
            requireNotNull(accessToken) { "Failed to get access token" }
            accessToken
        }
    }
    val entraTokenProvider: () -> String by lazy {
        { clientCredentialsTokenProvider("https://graph.microsoft.com/.default") }
    }

    val kafkaStreamsConsumerId = "dp-saksbehandling-streams-consumer-v1"
    val kafkaStreamProperties by lazy {
        KafkaConfiguration.kafkaStreamsConfiguration(consumerId = kafkaStreamsConsumerId)
    }

    val dpMeldingOmVedtakBaseUrl = "http://dp-melding-om-vedtak"
    val dpMeldingOmVedtakOboExchanger: (String) -> String by lazy {
        { token: String ->
            val accessToken = azureAdClient.onBehalfOf(token, dpMeldingOmVedtakScope).access_token
            requireNotNull(accessToken) { "Failed to get access token" }
            accessToken
        }
    }

    val versjon by lazy {
        properties.getOrElse(Key("NAIS_APP_IMAGE", stringType)) {
            logger.error { "Mangler dp-saksbehandling versjon" }
            "Ukjent"
        }
    }
}
