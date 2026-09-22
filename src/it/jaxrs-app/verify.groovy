import groovy.json.JsonSlurper

File spec = new File(basedir, 'target/generated-openapi/library-api.json')
assert spec.isFile(): "OpenAPI document was not generated"

String log = new File(basedir, 'build.log').text
assert log.contains('Scanning 4 JAX-RS resources')   // 3 root resources + the Application subclass
assert !log.contains('Spring MVC controllers')        // scanSpring=false

def api = new JsonSlurper().parse(spec)

// ---- OpenAPI 3.1 document
assert api.openapi == '3.1.0'
assert api.info == [title: 'Library API', version: '2.0.0']
assert api.tags.find { it.name == 'Books' }?.description == 'Library catalogue'

// ---- every path carries the @ApplicationPath("api") prefix; ReviewResource only via its locator
def expectedPaths = [
        '/api/authors',
        '/api/authors/{id}',
        '/api/books',
        '/api/books/count',
        '/api/books/reindex',
        '/api/books/search',
        '/api/books/{isbn}',
        '/api/books/{isbn}/cover',
        '/api/books/{isbn}/reviews',
        '/api/sessions',
]
assert api.paths.keySet() as List == expectedPaths

def books = api.paths['/api/books']
def book = api.paths['/api/books/{isbn}']

// ---- query params are optional in JAX-RS, class-level @Produces applies
assert books.get.summary == 'List books'
assert books.get.parameters*.name == ['author', 'limit']
assert books.get.parameters.every { it.in == 'query' && !it.required }
assert books.get.responses['200'].content['application/json'].schema.items.'$ref' == '#/components/schemas/Book'

// ---- unannotated parameter = body (@Context skipped); Response entity described by @ApiResponse
assert books.post.requestBody.content['application/json'].schema.'$ref' == '#/components/schemas/Book'
assert books.post.parameters == null
assert books.post.responses.keySet() as List == ['201', '409']
assert books.post.responses['201'].content['application/json'].schema.'$ref' == '#/components/schemas/Book'
assert books.post.responses['409'].description == 'ISBN already registered'

// ---- {isbn: [0-9-]+} normalised; void -> 204
assert book.get.summary == 'Find a book by ISBN'
assert book.get.parameters == [[name: 'isbn', in: 'path', required: true, schema: [type: 'string']]]
assert book.delete.responses.keySet() as List == ['204']

// ---- jakarta.ws.rs.core.Response without @ApiResponse: no invented schema
def cover = api.paths['/api/books/{isbn}/cover'].get
assert cover.responses['200'].content == null

// ---- CompletionStage<Integer> unwrapped, method-level @Produces wins
assert api.paths['/api/books/count'].get.responses['200'].content['text/plain'].schema == [type: 'integer', format: 'int32']

// ---- @Suspended AsyncResponse: no body, no parameter, entity unknown
def reindex = api.paths['/api/books/reindex'].post
assert reindex.parameters == null && reindex.requestBody == null
assert reindex.responses['200'].content == null

// ---- @BeanParam fields expanded, @DefaultValue respected
def search = api.paths['/api/books/search'].get
assert search.parameters.collect { "${it.in}:${it.name}" } == ['query:q', 'query:genre', 'query:page', 'header:Accept-Language']
assert search.parameters.find { it.name == 'genre' }.schema.enum == ['NOVEL', 'SCIENCE', 'HISTORY']

// ---- sub-resource locator: path param of the locator is inherited by every sub-resource method
def reviews = api.paths['/api/books/{isbn}/reviews']
assert reviews.get.parameters*.name == ['isbn', 'minStars']
assert reviews.get.tags == ['Books']
assert reviews.post.parameters*.name == ['isbn']
assert reviews.post.requestBody.content['application/json'].schema.'$ref' == '#/components/schemas/Review'

// ---- annotations inherited from the AuthorApi interface
assert api.paths['/api/authors'].get.tags == ['Authors']
assert api.paths['/api/authors/{id}'].get.parameters[0].schema == [type: 'integer', format: 'int64']
assert api.paths['/api/authors/{id}'].get.responses['200'].content['application/json'].schema.'$ref' == '#/components/schemas/Author'

// ---- form parameters and cookies, @Deprecated
def sessions = api.paths['/api/sessions']
def form = sessions.post.requestBody.content['application/x-www-form-urlencoded'].schema
assert form.properties.keySet() as List == ['username', 'password']
assert sessions.delete.parameters == [[name: 'SESSION', in: 'cookie', schema: [type: 'string']]]
assert sessions.delete.deprecated

// ---- schemas, bean validation, unique operationIds across resources
def schemas = api.components.schemas
assert schemas.keySet() as List == ['Author', 'Book', 'Review', 'Session']
assert schemas.Book.required as Set == ['isbn', 'title'] as Set
assert schemas.Book.properties.published.format == 'date'

def operationIds = api.paths.values().collectMany { it.values()*.operationId }
assert operationIds.size() == operationIds.unique(false).size()

return true
