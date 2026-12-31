# Cognito development setup

The CloudFormation stack creates a Lite user pool, classic hosted UI domain,
public client with authorization code flow, and four groups. The Lite development
client uses 15-minute access tokens and one-hour refresh tokens without rotation.
AWS charges can apply. Use an approved development account and region.
Keep credentials outside the repository. No AWS credentials are needed by Spring.

## Provision

Set AWS_PROFILE, AWS_REGION and a unique lowercase COGNITO_DOMAIN_PREFIX in your
shell. Use a standard commercial AWS region. The default callback is
`http://localhost:8080/swagger-ui/oauth2-redirect.html`. Use HTTPS for a deployed
callback and override CallbackUrl when deploying the stack.

```bash
aws sts get-caller-identity
aws cloudformation create-stack --template-body file://infra/cognito.yaml \
  --stack-name nexus-dev-auth --region "$AWS_REGION" \
  --parameters ParameterKey=DomainPrefix,ParameterValue="$COGNITO_DOMAIN_PREFIX" \
  --disable-rollback
aws cloudformation wait stack-create-complete --stack-name nexus-dev-auth --region "$AWS_REGION"
aws cloudformation describe-stacks --stack-name nexus-dev-auth \
  --region "$AWS_REGION" --query 'Stacks[0].Outputs' --output table
```

This preserves successful resources on failure. They may incur charges.
For a stack created with `--disable-rollback` in `CREATE_FAILED`, inspect the failed events and fix the cause
before retrying. Creating the tagged pool requires both `CreateUserPool` and
`TagResource`. The retry requires `UpdateStack` on this stack.

```bash
aws cloudformation describe-stack-events --stack-name nexus-dev-auth \
  --region "$AWS_REGION" --query 'StackEvents[?ResourceStatus==`CREATE_FAILED`].[LogicalResourceId,ResourceStatusReason]'
aws cloudformation update-stack --template-body file://infra/cognito.yaml \
  --stack-name nexus-dev-auth --region "$AWS_REGION" \
  --parameters ParameterKey=DomainPrefix,UsePreviousValue=true --disable-rollback
aws cloudformation wait stack-update-complete --stack-name nexus-dev-auth --region "$AWS_REGION"
aws cloudformation describe-stacks --stack-name nexus-dev-auth \
  --region "$AWS_REGION" --query 'Stacks[0].Outputs' --output table
```

## Run the API

Use the Region, PoolId, ClientId and DomainPrefix outputs for the four environment
variables below. Remove any generic issuer or JWK URL overrides first. Keep
the existing PostgreSQL settings in the local .env file.

```bash
export COGNITO_REGION="$AWS_REGION"
export COGNITO_USER_POOL_ID="<PoolId>"
export COGNITO_CLIENT_ID="<ClientId>"
export COGNITO_DOMAIN_PREFIX="<DomainPrefix>"
./mvnw spring-boot:run -Dspring-boot.run.profiles=local,cognito
```

## Sign in and test

1. Open http://localhost:8080/swagger-ui/index.html and choose Authorize, then
   cognito. Select openid and email. Swagger uses authorization code with PKCE.
   Register a test user in the hosted UI and verify the email. Password recovery
   is handled there too. A user without a group gets 403 on protected endpoints.
2. As the pool administrator, grant the test user CUSTOMER using their Cognito
   username. Only trusted operators should grant staff roles.
3. Sign in again to obtain an access token with the new group. GET /api/v1/products
   should return 200. GET /api/v1/admin/dead-letters should return 403.

```bash
aws cognito-idp admin-add-user-to-group --region "$COGNITO_REGION" \
  --user-pool-id "$COGNITO_USER_POOL_ID" --username "<username>" --group-name CUSTOMER
```

The API checks the signature, issuer, expiration, subject, token_use=access and
client_id. It reads only cognito:groups for permissions. The legacy nexus.admin
scope and generic roles claim grant no permissions here. Checkout calls UserInfo
before opening the order transaction and requires the same subject and a verified
email. Use the access token in Postman. Never paste tokens into source control.

Local integration tests need PostgreSQL but no AWS account. Run
`./mvnw -Dtest=CognitoAccessTest test` with the local profile and no live issuer
overrides. The tests serve public keys and UserInfo on loopback.
