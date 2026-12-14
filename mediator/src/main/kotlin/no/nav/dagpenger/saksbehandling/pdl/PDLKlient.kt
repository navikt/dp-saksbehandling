package no.nav.dagpenger.saksbehandling.pdl

import no.nav.dagpenger.pdl.PDLIdent

interface PDLKlient {
    suspend fun erAdressebeskyttet(ident: String): Result<Boolean>

    suspend fun person(ident: String): Result<PDLPersonIntern>

    suspend fun identer(ident: String): Result<List<PDLIdent>>
}
