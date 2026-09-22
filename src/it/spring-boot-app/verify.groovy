import groovy.json.JsonSlurper

File spec = new File(basedir, 'target/generated-openapi/openapi.json')
assert spec.isFile(): "OpenAPI document was not generated"

String log = new File(basedir, 'build.log').text
assert log.contains('Scanning 3 Spring MVC controllers')
assert !log.contains('JAX-RS resources')

def api = new JsonSlurper().parse(spec)

// ---- document metadata from the plugin configuration
assert api.openapi == '3.0.3'
assert api.info.title == 'Shop API'
assert api.info.version == '1.2.3'
assert api.info.description == 'Spring Boot sample for java2openapi-maven-plugin'
assert api.servers*.url == ['http://localhost:8080']
assert api.tags.find { it.name == 'Products' }?.description == 'Product catalogue'

// ---- exactly the expected endpoints, sorted for stable output
def expectedPaths = [
        '/api/customers',
        '/api/customers/{id}',
        '/api/orders/{orderId}',
        '/api/orders/{orderId}/status',
        '/api/products',
        '/api/products/search',
        '/api/products/{id}',
        '/api/products/{id}/image',
]
assert api.paths.keySet() as List == expectedPaths

def products = api.paths['/api/products']
def product = api.paths['/api/products/{id}']

// ---- GET /api/products: generic return type, defaultValue / required=false params
assert products.get.summary == 'List products'
assert products.get.tags == ['Products']
assert products.get.parameters*.name == ['page', 'category']
assert products.get.parameters.every { it.in == 'query' && !it.required }
assert products.get.parameters[1].schema.enum == ['BOOKS', 'ELECTRONICS', 'GARDEN']
assert products.get.responses['200'].content['application/json'].schema.'$ref' == '#/components/schemas/PageResponseProduct'

// ---- POST /api/products: @ResponseStatus(CREATED) and a validated @RequestBody
assert products.post.requestBody.required
assert products.post.requestBody.content['application/json'].schema.'$ref' == '#/components/schemas/NewProduct'
assert products.post.responses.keySet() as List == ['201']
assert products.post.responses['201'].content['application/json'].schema.'$ref' == '#/components/schemas/Product'

// ---- GET /api/products/{id}: ResponseEntity unwrapped, @ApiResponse declarations applied
assert product.get.summary == 'Find a product'
assert product.get.parameters[0] == [name: 'id', in: 'path', required: true, schema: [type: 'integer', format: 'int64']]
assert product.get.responses['200'].description == 'The product'
assert product.get.responses['200'].content['application/json'].schema.'$ref' == '#/components/schemas/Product'
assert product.get.responses['404'].description == 'No such product'

// ---- PUT /api/products/{id:\d+}: regex removed from the template
assert product.put.operationId == 'update'
assert product.put.parameters*.name == ['id']

// ---- DELETE with @ResponseStatus(NO_CONTENT)
assert product.delete.responses.keySet() as List == ['204']
assert product.delete.responses['204'].content == null

// ---- header + Optional query parameter + swagger @Parameter description
def search = api.paths['/api/products/search'].get
assert search.parameters.find { it.name == 'X-Tenant' }.with { it.in == 'header' && it.required }
assert search.parameters.find { it.name == 'q' }.with { it.in == 'query' && !it.required && it.description == 'Free-text query' }
assert search.responses['200'].content['application/json'].schema.items.'$ref' == '#/components/schemas/Product'

// ---- multipart upload, void return keeps Spring's default 200
def upload = api.paths['/api/products/{id}/image'].post
def form = upload.requestBody.content['multipart/form-data'].schema
assert form.properties.file == [type: 'string', format: 'binary']
assert form.required == ['file']
assert upload.responses.keySet() as List == ['200']

// ---- @Hidden endpoint and the @Service class are not documented
assert !api.paths.keySet().any { it.contains('internal') }

// ---- mappings inherited from an interface (contract-first controller)
def order = api.paths['/api/orders/{orderId}'].get
assert order.operationId == 'getOrder'
assert order.summary == 'Get an order'
assert order.tags == ['Orders']
assert order.responses['200'].content['application/json'].schema.'$ref' == '#/components/schemas/Order'
def status = api.paths['/api/orders/{orderId}/status'].patch
assert status.parameters*.name == ['orderId', 'status']
assert status.parameters[1].required

// ---- mappings inherited from a generic base class, type variables resolved
def customer = api.paths['/api/customers/{id}'].get
assert customer.tags == ['Customer']
assert customer.parameters[0].schema == [type: 'integer', format: 'int64']
assert customer.responses['200'].content['application/json'].schema.'$ref' == '#/components/schemas/Customer'
assert api.paths['/api/customers'].get.responses['200'].content['application/json'].schema.items.'$ref' == '#/components/schemas/Customer'

// ---- schemas: records, jakarta.validation constraints, unique operationIds
def schemas = api.components.schemas
assert schemas.keySet() as List == ['Customer', 'NewProduct', 'Order', 'PageResponseProduct', 'Product']
assert schemas.NewProduct.required as Set == ['name', 'price', 'category'] as Set
assert schemas.NewProduct.properties.name.maxLength == 80
assert schemas.Order.properties.createdAt.format == 'date-time'
assert schemas.Product.description == 'A product of the catalogue'

def operationIds = api.paths.values().collectMany { it.values()*.operationId }
assert operationIds.size() == operationIds.unique(false).size()

return true
