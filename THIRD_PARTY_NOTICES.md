# Third-party notices

Driveway 0.4.0 is under the Apache License 2.0 (LICENSE, with its NOTICE). Its file engine
is built from the Go modules below, compiled into the app unmodified, except two:
`github.com/cloudsoda/sddl` (LGPL-3.0) is replaced by Driveway's own Apache-2.0 code in
`engine/third_party/sddl`, and none of it is in the app. `github.com/t3rm1n4l/go-mega` (MIT) is a
modified copy, in `engine/third_party/go-mega`: one function, `api_request` in `mega.go`, is
changed, so that a request that failed is reported as failed. The app shows every license text in
full under **Settings, About, Open-source notices**. The app also bundles the Figtree
typeface (SIL Open Font License 1.1) and Material Symbols icons (Apache-2.0); their notices are in
`tools/notices`.

Trademarks: Box is a trademark of Box, Inc., Dropbox of Dropbox, Inc. and OneDrive of Microsoft
Corporation. Driveway names these services in text only, to say which it connects to, and shows none
of their logos (docs/BRAND-MARKS.md). Driveway is not affiliated with, sponsored or endorsed by any
of them.

MPL-2.0 components are used unmodified; their source is at the links below.

| Licenses | Components |
|---|---|
| MIT | 83 |
| Apache-2.0 | 67 |
| BSD-3-Clause | 46 |
| BSD-2-Clause | 9 |
| MPL-2.0 | 5 |
| ISC | 4 |
| UPL-1.0 | 1 |
| CC0-1.0 | 1 |

| Component | Version | License |
|---|---|---|
| [cloud.google.com/go/auth](https://pkg.go.dev/cloud.google.com/go/auth@v0.20.0) | v0.20.0 | Apache-2.0 |
| [cloud.google.com/go/auth/oauth2adapt](https://pkg.go.dev/cloud.google.com/go/auth/oauth2adapt@v0.2.8) | v0.2.8 | Apache-2.0 |
| [cloud.google.com/go/compute/metadata](https://pkg.go.dev/cloud.google.com/go/compute/metadata@v0.9.0) | v0.9.0 | Apache-2.0 |
| [github.com/Azure/azure-sdk-for-go/sdk/azcore](https://pkg.go.dev/github.com/Azure/azure-sdk-for-go/sdk/azcore@v1.22.0) | v1.22.0 | MIT |
| [github.com/Azure/azure-sdk-for-go/sdk/azidentity](https://pkg.go.dev/github.com/Azure/azure-sdk-for-go/sdk/azidentity@v1.14.0) | v1.14.0 | MIT |
| [github.com/Azure/azure-sdk-for-go/sdk/internal](https://pkg.go.dev/github.com/Azure/azure-sdk-for-go/sdk/internal@v1.12.0) | v1.12.0 | MIT |
| [github.com/Azure/azure-sdk-for-go/sdk/storage/azblob](https://pkg.go.dev/github.com/Azure/azure-sdk-for-go/sdk/storage/azblob@v1.8.0) | v1.8.0 | MIT |
| [github.com/Azure/azure-sdk-for-go/sdk/storage/azfile](https://pkg.go.dev/github.com/Azure/azure-sdk-for-go/sdk/storage/azfile@v1.7.0) | v1.7.0 | MIT |
| [github.com/Azure/go-ntlmssp](https://pkg.go.dev/github.com/Azure/go-ntlmssp@v0.1.1) | v0.1.1 | MIT |
| [github.com/AzureAD/microsoft-authentication-library-for-go/apps](https://pkg.go.dev/github.com/AzureAD/microsoft-authentication-library-for-go/apps@v1.7.2) | v1.7.2 | MIT |
| [github.com/FilenCloudDienste/filen-sdk-go/filen](https://pkg.go.dev/github.com/FilenCloudDienste/filen-sdk-go/filen@v0.0.39) | v0.0.39 | MIT |
| [github.com/Files-com/files-sdk-go/v3](https://pkg.go.dev/github.com/Files-com/files-sdk-go/v3@v3.3.194) | v3.3.194 | MIT |
| [github.com/IBM/go-sdk-core/v5/core](https://pkg.go.dev/github.com/IBM/go-sdk-core/v5/core@v5.23.1) | v5.23.1 | Apache-2.0 |
| [github.com/Max-Sum/base32768](https://pkg.go.dev/github.com/Max-Sum/base32768@v0.0.0-20230304063302-18e6ce5945fd) | v0.0.0-20230304063302-18e6ce5945fd | MIT |
| [github.com/ProtonMail/bcrypt](https://pkg.go.dev/github.com/ProtonMail/bcrypt@v0.0.0-20211005172633-e235017c1baf) | v0.0.0-20211005172633-e235017c1baf | BSD-3-Clause |
| [github.com/ProtonMail/gluon](https://pkg.go.dev/github.com/ProtonMail/gluon@v0.17.1-0.20230724134000-308be39be96e) | v0.17.1-0.20230724134000-308be39be96e | MIT |
| [github.com/ProtonMail/go-crypto](https://pkg.go.dev/github.com/ProtonMail/go-crypto@v1.4.1) | v1.4.1 | BSD-3-Clause |
| [github.com/ProtonMail/go-srp](https://pkg.go.dev/github.com/ProtonMail/go-srp@v0.0.7) | v0.0.7 | MIT |
| [github.com/ProtonMail/gopenpgp/v3](https://pkg.go.dev/github.com/ProtonMail/gopenpgp/v3@v3.4.1) | v3.4.1 | MIT |
| [github.com/PuerkitoBio/goquery](https://pkg.go.dev/github.com/PuerkitoBio/goquery@v1.12.0) | v1.12.0 | BSD-3-Clause |
| [github.com/aalpar/deheap](https://pkg.go.dev/github.com/aalpar/deheap@v1.1.2) | v1.1.2 | MIT |
| [github.com/abbot/go-http-auth](https://pkg.go.dev/github.com/abbot/go-http-auth@v0.4.0) | v0.4.0 | Apache-2.0 |
| [github.com/adrg/xdg](https://pkg.go.dev/github.com/adrg/xdg@v0.5.3) | v0.5.3 | MIT |
| [github.com/andybalholm/cascadia](https://pkg.go.dev/github.com/andybalholm/cascadia@v1.3.4) | v1.3.4 | BSD-2-Clause |
| [github.com/apache/arrow-go/v18](https://pkg.go.dev/github.com/apache/arrow-go/v18@v18.7.0) | v18.7.0 | Apache-2.0 |
| [github.com/apache/arrow-go/v18](https://pkg.go.dev/github.com/apache/arrow-go/v18@v18.7.0) | v18.7.0 | BSD-3-Clause |
| [github.com/appscode/go-querystring/query](https://pkg.go.dev/github.com/appscode/go-querystring/query@v0.0.0-20170504095604-0126cfb3f1dc) | v0.0.0-20170504095604-0126cfb3f1dc | BSD-3-Clause |
| [github.com/aws/aws-sdk-go-v2](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2@v1.43.7) | v1.43.7 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/aws/protocol/eventstream](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/aws/protocol/eventstream@v1.7.18) | v1.7.18 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/config](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/config@v1.32.30) | v1.32.30 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/credentials](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/credentials@v1.19.29) | v1.19.29 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/feature/ec2/imds](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/feature/ec2/imds@v1.18.30) | v1.18.30 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/feature/s3/manager](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/feature/s3/manager@v1.22.34) | v1.22.34 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/internal/configsources](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/internal/configsources@v1.4.38) | v1.4.38 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/internal/endpoints/v2](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/internal/endpoints/v2@v2.7.38) | v2.7.38 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/internal/sync/singleflight](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/internal/sync/singleflight@v1.43.7) | v1.43.7 | BSD-3-Clause |
| [github.com/aws/aws-sdk-go-v2/internal/v4a](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/internal/v4a@v1.4.39) | v1.4.39 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/internal/accept-encoding](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/internal/accept-encoding@v1.13.17) | v1.13.17 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/internal/checksum](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/internal/checksum@v1.9.31) | v1.9.31 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/internal/presigned-url](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/internal/presigned-url@v1.13.38) | v1.13.38 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/internal/s3shared](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/internal/s3shared@v1.19.39) | v1.19.39 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/s3](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/s3@v1.107.3) | v1.107.3 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/signin](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/signin@v1.4.1) | v1.4.1 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/sso](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/sso@v1.32.1) | v1.32.1 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/ssooidc](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/ssooidc@v1.37.1) | v1.37.1 | Apache-2.0 |
| [github.com/aws/aws-sdk-go-v2/service/sts](https://pkg.go.dev/github.com/aws/aws-sdk-go-v2/service/sts@v1.44.1) | v1.44.1 | Apache-2.0 |
| [github.com/aws/smithy-go](https://pkg.go.dev/github.com/aws/smithy-go@v1.27.8) | v1.27.8 | Apache-2.0 |
| [github.com/aws/smithy-go/internal/sync/singleflight](https://pkg.go.dev/github.com/aws/smithy-go/internal/sync/singleflight@v1.27.8) | v1.27.8 | BSD-3-Clause |
| [github.com/bahlo/generic-list-go](https://pkg.go.dev/github.com/bahlo/generic-list-go@v0.2.0) | v0.2.0 | BSD-3-Clause |
| [github.com/beorn7/perks/quantile](https://pkg.go.dev/github.com/beorn7/perks/quantile@v1.0.1) | v1.0.1 | MIT |
| [github.com/boombuler/barcode](https://pkg.go.dev/github.com/boombuler/barcode@v1.1.0) | v1.1.0 | MIT |
| [github.com/bradenaw/juniper](https://pkg.go.dev/github.com/bradenaw/juniper@v0.15.3) | v0.15.3 | MIT |
| [github.com/buger/jsonparser](https://pkg.go.dev/github.com/buger/jsonparser@v1.2.0) | v1.2.0 | MIT |
| [github.com/calebcase/tmpfile](https://pkg.go.dev/github.com/calebcase/tmpfile@v1.0.3) | v1.0.3 | MIT |
| [github.com/cespare/xxhash/v2](https://pkg.go.dev/github.com/cespare/xxhash/v2@v2.3.0) | v2.3.0 | MIT |
| [github.com/chilts/sid](https://pkg.go.dev/github.com/chilts/sid@v0.0.0-20190607042430-660e94789ec9) | v0.0.0-20190607042430-660e94789ec9 | MIT |
| [github.com/clipperhouse/uax29/v2/graphemes](https://pkg.go.dev/github.com/clipperhouse/uax29/v2/graphemes@v2.7.0) | v2.7.0 | MIT |
| [github.com/cloudflare/circl](https://pkg.go.dev/github.com/cloudflare/circl@v1.6.4) | v1.6.4 | BSD-3-Clause |
| [github.com/cloudinary/cloudinary-go/v2](https://pkg.go.dev/github.com/cloudinary/cloudinary-go/v2@v2.16.0) | v2.16.0 | MIT |
| [github.com/cloudsoda/go-smb2](https://pkg.go.dev/github.com/cloudsoda/go-smb2@v0.0.0-20260701064823-d8c5600d73b8) | v0.0.0-20260701064823-d8c5600d73b8 | BSD-2-Clause |
| [github.com/cloudsoda/sddl](engine/third_party/sddl) | Driveway's own code in its place | Apache-2.0 |
| [github.com/colinmarc/hdfs/v2](https://pkg.go.dev/github.com/colinmarc/hdfs/v2@v2.4.0) | v2.4.0 | MIT |
| [github.com/coreos/go-semver/semver](https://pkg.go.dev/github.com/coreos/go-semver/semver@v0.3.1) | v0.3.1 | Apache-2.0 |
| [github.com/coreos/go-systemd/v22](https://pkg.go.dev/github.com/coreos/go-systemd/v22@v22.6.0) | v22.6.0 | Apache-2.0 |
| [github.com/creasty/defaults](https://pkg.go.dev/github.com/creasty/defaults@v1.8.0) | v1.8.0 | MIT |
| [github.com/cronokirby/saferith](https://pkg.go.dev/github.com/cronokirby/saferith@v0.33.1-0.20250226174546-1f11f94ce488) | v0.33.1-0.20250226174546-1f11f94ce488 | MIT |
| [github.com/davecgh/go-spew/spew](https://pkg.go.dev/github.com/davecgh/go-spew/spew@v1.1.2-0.20180830191138-d8f796af33cc) | v1.1.2-0.20180830191138-d8f796af33cc | ISC |
| [github.com/dromara/dongle/md2](https://pkg.go.dev/github.com/dromara/dongle/md2@v1.0.1) | v1.0.1 | MIT |
| [github.com/dropbox/dropbox-sdk-go-unofficial/v6/dropbox](https://pkg.go.dev/github.com/dropbox/dropbox-sdk-go-unofficial/v6/dropbox@v6.4.0) | v6.4.0 | MIT |
| [github.com/emersion/go-message](https://pkg.go.dev/github.com/emersion/go-message@v0.18.2) | v0.18.2 | MIT |
| [github.com/emersion/go-vcard](https://pkg.go.dev/github.com/emersion/go-vcard@v0.0.0-20260618161152-d854b7e0e2d3) | v0.0.0-20260618161152-d854b7e0e2d3 | MIT |
| [github.com/felixge/httpsnoop](https://pkg.go.dev/github.com/felixge/httpsnoop@v1.1.0) | v1.1.0 | MIT |
| [github.com/flynn/noise](https://pkg.go.dev/github.com/flynn/noise@v1.1.0) | v1.1.0 | BSD-3-Clause |
| [github.com/gabriel-vasile/mimetype](https://pkg.go.dev/github.com/gabriel-vasile/mimetype@v1.4.13) | v1.4.13 | MIT |
| [github.com/geoffgarside/ber](https://pkg.go.dev/github.com/geoffgarside/ber@v1.2.0) | v1.2.0 | BSD-3-Clause |
| [github.com/go-chi/chi/v5](https://pkg.go.dev/github.com/go-chi/chi/v5@v5.3.1) | v5.3.1 | MIT |
| [github.com/go-logr/logr](https://pkg.go.dev/github.com/go-logr/logr@v1.4.3) | v1.4.3 | Apache-2.0 |
| [github.com/go-logr/stdr](https://pkg.go.dev/github.com/go-logr/stdr@v1.2.2) | v1.2.2 | Apache-2.0 |
| [github.com/go-openapi/errors](https://pkg.go.dev/github.com/go-openapi/errors@v0.22.8) | v0.22.8 | Apache-2.0 |
| [github.com/go-openapi/strfmt](https://pkg.go.dev/github.com/go-openapi/strfmt@v0.27.0) | v0.27.0 | Apache-2.0 |
| [github.com/go-playground/locales](https://pkg.go.dev/github.com/go-playground/locales@v0.14.1) | v0.14.1 | MIT |
| [github.com/go-playground/universal-translator](https://pkg.go.dev/github.com/go-playground/universal-translator@v0.18.1) | v0.18.1 | MIT |
| [github.com/go-playground/validator/v10](https://pkg.go.dev/github.com/go-playground/validator/v10@v10.30.3) | v10.30.3 | MIT |
| [github.com/go-resty/resty/v2](https://pkg.go.dev/github.com/go-resty/resty/v2@v2.17.2) | v2.17.2 | MIT |
| [github.com/go-viper/mapstructure/v2](https://pkg.go.dev/github.com/go-viper/mapstructure/v2@v2.5.0) | v2.5.0 | MIT |
| [github.com/goccy/go-json](https://pkg.go.dev/github.com/goccy/go-json@v0.10.6) | v0.10.6 | MIT |
| [github.com/gofrs/flock](https://pkg.go.dev/github.com/gofrs/flock@v0.13.0) | v0.13.0 | BSD-3-Clause |
| [github.com/gogo/protobuf](https://pkg.go.dev/github.com/gogo/protobuf@v1.3.2) | v1.3.2 | BSD-3-Clause |
| [github.com/golang-jwt/jwt/v4](https://pkg.go.dev/github.com/golang-jwt/jwt/v4@v4.5.2) | v4.5.2 | MIT |
| [github.com/golang-jwt/jwt/v5](https://pkg.go.dev/github.com/golang-jwt/jwt/v5@v5.3.1) | v5.3.1 | MIT |
| [github.com/google/flatbuffers/go](https://pkg.go.dev/github.com/google/flatbuffers/go@v25.12.19) | v25.12.19 | Apache-2.0 |
| [github.com/google/s2a-go](https://pkg.go.dev/github.com/google/s2a-go@v0.1.9) | v0.1.9 | Apache-2.0 |
| [github.com/google/uuid](https://pkg.go.dev/github.com/google/uuid@v1.6.0) | v1.6.0 | BSD-3-Clause |
| [github.com/googleapis/enterprise-certificate-proxy/client](https://pkg.go.dev/github.com/googleapis/enterprise-certificate-proxy/client@v0.3.18) | v0.3.18 | Apache-2.0 |
| [github.com/googleapis/gax-go/v2](https://pkg.go.dev/github.com/googleapis/gax-go/v2@v2.22.0) | v2.22.0 | BSD-3-Clause |
| [github.com/gorilla/schema](https://pkg.go.dev/github.com/gorilla/schema@v1.4.1) | v1.4.1 | BSD-3-Clause |
| [github.com/hashicorp/errwrap](https://pkg.go.dev/github.com/hashicorp/errwrap@v1.0.0) | v1.0.0 | MPL-2.0 |
| [github.com/hashicorp/go-cleanhttp](https://pkg.go.dev/github.com/hashicorp/go-cleanhttp@v0.5.2) | v0.5.2 | MPL-2.0 |
| [github.com/hashicorp/go-multierror](https://pkg.go.dev/github.com/hashicorp/go-multierror@v1.1.1) | v1.1.1 | MPL-2.0 |
| [github.com/hashicorp/go-retryablehttp](https://pkg.go.dev/github.com/hashicorp/go-retryablehttp@v0.7.8) | v0.7.8 | MPL-2.0 |
| [github.com/hashicorp/go-uuid](https://pkg.go.dev/github.com/hashicorp/go-uuid@v1.0.3) | v1.0.3 | MPL-2.0 |
| [github.com/internxt/rclone-adapter](https://pkg.go.dev/github.com/internxt/rclone-adapter@v0.0.0-20260708165336-dd6561bacfa2) | v0.0.0-20260708165336-dd6561bacfa2 | MIT |
| [github.com/jcmturner/aescts/v2](https://pkg.go.dev/github.com/jcmturner/aescts/v2@v2.0.0) | v2.0.0 | Apache-2.0 |
| [github.com/jcmturner/dnsutils/v2](https://pkg.go.dev/github.com/jcmturner/dnsutils/v2@v2.0.0) | v2.0.0 | Apache-2.0 |
| [github.com/jcmturner/gofork](https://pkg.go.dev/github.com/jcmturner/gofork@v1.7.6) | v1.7.6 | BSD-3-Clause |
| [github.com/jcmturner/goidentity/v6](https://pkg.go.dev/github.com/jcmturner/goidentity/v6@v6.0.1) | v6.0.1 | Apache-2.0 |
| [github.com/jcmturner/gokrb5/v8](https://pkg.go.dev/github.com/jcmturner/gokrb5/v8@v8.4.4) | v8.4.4 | Apache-2.0 |
| [github.com/jcmturner/rpc/v2](https://pkg.go.dev/github.com/jcmturner/rpc/v2@v2.0.3) | v2.0.3 | Apache-2.0 |
| [github.com/jlaffaye/ftp](https://pkg.go.dev/github.com/jlaffaye/ftp@v0.2.1-0.20251026020404-6602e981a1bb) | v0.2.1-0.20251026020404-6602e981a1bb | ISC |
| [github.com/jtolio/noiseconn](https://pkg.go.dev/github.com/jtolio/noiseconn@v0.0.0-20231127013910-f6d9ecbf1de7) | v0.0.0-20231127013910-f6d9ecbf1de7 | MIT |
| [github.com/jzelinskie/whirlpool](https://pkg.go.dev/github.com/jzelinskie/whirlpool@v0.0.0-20201016144138-0675e54bb004) | v0.0.0-20201016144138-0675e54bb004 | BSD-3-Clause |
| [github.com/klauspost/compress](https://pkg.go.dev/github.com/klauspost/compress@v1.19.0) | v1.19.0 | Apache-2.0 |
| [github.com/klauspost/compress](https://pkg.go.dev/github.com/klauspost/compress@v1.19.0) | v1.19.0 | BSD-3-Clause |
| [github.com/klauspost/compress](https://pkg.go.dev/github.com/klauspost/compress@v1.19.0) | v1.19.0 | MIT |
| [github.com/klauspost/compress/internal/snapref](https://pkg.go.dev/github.com/klauspost/compress/internal/snapref@v1.19.0) | v1.19.0 | BSD-3-Clause |
| [github.com/klauspost/compress/zstd/internal/xxhash](https://pkg.go.dev/github.com/klauspost/compress/zstd/internal/xxhash@v1.19.0) | v1.19.0 | MIT |
| [github.com/klauspost/cpuid/v2](https://pkg.go.dev/github.com/klauspost/cpuid/v2@v2.4.0) | v2.4.0 | MIT |
| [github.com/koofr/go-httpclient](https://pkg.go.dev/github.com/koofr/go-httpclient@v0.0.0-20240520111329-e20f8f203988) | v0.0.0-20240520111329-e20f8f203988 | MIT |
| [github.com/koofr/go-koofrclient](https://pkg.go.dev/github.com/koofr/go-koofrclient@v0.0.0-20221207135200-cbd7fc9ad6a6) | v0.0.0-20221207135200-cbd7fc9ad6a6 | MIT |
| [github.com/kr/fs](https://pkg.go.dev/github.com/kr/fs@v0.1.0) | v0.1.0 | BSD-3-Clause |
| [github.com/kylelemons/godebug](https://pkg.go.dev/github.com/kylelemons/godebug@v1.1.0) | v1.1.0 | Apache-2.0 |
| [github.com/lanrat/extsort](https://pkg.go.dev/github.com/lanrat/extsort@v1.4.2) | v1.4.2 | Apache-2.0 |
| [github.com/leodido/go-urn](https://pkg.go.dev/github.com/leodido/go-urn@v1.4.0) | v1.4.0 | MIT |
| [github.com/lpar/calendar](https://pkg.go.dev/github.com/lpar/calendar@v0.2.0) | v0.2.0 | BSD-3-Clause |
| [github.com/mailru/easyjson](https://pkg.go.dev/github.com/mailru/easyjson@v0.9.2) | v0.9.2 | MIT |
| [github.com/mattn/go-colorable](https://pkg.go.dev/github.com/mattn/go-colorable@v0.1.15) | v0.1.15 | MIT |
| [github.com/mattn/go-isatty](https://pkg.go.dev/github.com/mattn/go-isatty@v0.0.23) | v0.0.23 | MIT |
| [github.com/mattn/go-runewidth](https://pkg.go.dev/github.com/mattn/go-runewidth@v0.0.24) | v0.0.24 | MIT |
| [github.com/mitchellh/go-homedir](https://pkg.go.dev/github.com/mitchellh/go-homedir@v1.1.0) | v1.1.0 | MIT |
| [github.com/munnerz/goautoneg](https://pkg.go.dev/github.com/munnerz/goautoneg@v0.0.0-20191010083416-a7dc8b61c822) | v0.0.0-20191010083416-a7dc8b61c822 | BSD-3-Clause |
| [github.com/ncw/swift/v2](https://pkg.go.dev/github.com/ncw/swift/v2@v2.0.5) | v2.0.5 | MIT |
| [github.com/oklog/ulid/v2](https://pkg.go.dev/github.com/oklog/ulid/v2@v2.1.1) | v2.1.1 | Apache-2.0 |
| [github.com/oracle/oci-go-sdk/v65](https://pkg.go.dev/github.com/oracle/oci-go-sdk/v65@v65.121.0) | v65.121.0 | Apache-2.0 |
| [github.com/oracle/oci-go-sdk/v65](https://pkg.go.dev/github.com/oracle/oci-go-sdk/v65@v65.121.0) | v65.121.0 | UPL-1.0 |
| [github.com/panjf2000/ants/v2](https://pkg.go.dev/github.com/panjf2000/ants/v2@v2.12.1) | v2.12.1 | MIT |
| [github.com/pengsrc/go-shared](https://pkg.go.dev/github.com/pengsrc/go-shared@v0.2.1-0.20190131101655-1999055a4a14) | v0.2.1-0.20190131101655-1999055a4a14 | Apache-2.0 |
| [github.com/peterh/liner](https://pkg.go.dev/github.com/peterh/liner@v1.2.2) | v1.2.2 | MIT |
| [github.com/pierrec/lz4/v4](https://pkg.go.dev/github.com/pierrec/lz4/v4@v4.1.27) | v4.1.27 | BSD-3-Clause |
| [github.com/pkg/browser](https://pkg.go.dev/github.com/pkg/browser@v0.0.0-20240102092130-5ac0b6a4141c) | v0.0.0-20240102092130-5ac0b6a4141c | BSD-2-Clause |
| [github.com/pkg/errors](https://pkg.go.dev/github.com/pkg/errors@v0.9.1) | v0.9.1 | BSD-2-Clause |
| [github.com/pkg/sftp](https://pkg.go.dev/github.com/pkg/sftp@v1.13.11) | v1.13.11 | BSD-2-Clause |
| [github.com/pkg/xattr](https://pkg.go.dev/github.com/pkg/xattr@v0.4.12) | v0.4.12 | BSD-2-Clause |
| [github.com/pmezard/go-difflib/difflib](https://pkg.go.dev/github.com/pmezard/go-difflib/difflib@v1.0.1-0.20181226105442-5d4384ee4fb2) | v1.0.1-0.20181226105442-5d4384ee4fb2 | BSD-3-Clause |
| [github.com/pquerna/otp](https://pkg.go.dev/github.com/pquerna/otp@v1.5.0) | v1.5.0 | Apache-2.0 |
| [github.com/prometheus/client_golang/prometheus](https://pkg.go.dev/github.com/prometheus/client_golang/prometheus@v1.23.2) | v1.23.2 | Apache-2.0 |
| [github.com/prometheus/client_model/go](https://pkg.go.dev/github.com/prometheus/client_model/go@v0.6.2) | v0.6.2 | Apache-2.0 |
| [github.com/prometheus/common](https://pkg.go.dev/github.com/prometheus/common@v0.70.0) | v0.70.0 | Apache-2.0 |
| [github.com/prometheus/procfs](https://pkg.go.dev/github.com/prometheus/procfs@v0.21.1) | v0.21.1 | Apache-2.0 |
| [github.com/putdotio/go-putio/putio](https://pkg.go.dev/github.com/putdotio/go-putio/putio@v0.0.0-20200123120452-16d982cac2b8) | v0.0.0-20200123120452-16d982cac2b8 | MIT |
| [github.com/rasky/go-xdr/xdr2](https://pkg.go.dev/github.com/rasky/go-xdr/xdr2@v0.0.0-20170124162913-1a41d1a06c93) | v0.0.0-20170124162913-1a41d1a06c93 | ISC |
| [github.com/rclone/Proton-API-Bridge](https://pkg.go.dev/github.com/rclone/Proton-API-Bridge@v1.0.5) | v1.0.5 | MIT |
| [github.com/rclone/go-proton-api](https://pkg.go.dev/github.com/rclone/go-proton-api@v1.0.4) | v1.0.4 | MIT |
| [github.com/rclone/rclone](https://pkg.go.dev/github.com/rclone/rclone@v1.75.1) | v1.75.1 | MIT |
| [github.com/relvacode/iso8601](https://pkg.go.dev/github.com/relvacode/iso8601@v1.7.0) | v1.7.0 | MIT |
| [github.com/rfjakob/eme](https://pkg.go.dev/github.com/rfjakob/eme@v1.2.0) | v1.2.0 | MIT |
| [github.com/sabhiram/go-gitignore](https://pkg.go.dev/github.com/sabhiram/go-gitignore@v0.0.0-20210923224102-525f6e181f06) | v0.0.0-20210923224102-525f6e181f06 | MIT |
| [github.com/samber/lo](https://pkg.go.dev/github.com/samber/lo@v1.53.0) | v1.53.0 | MIT |
| [github.com/shirou/gopsutil/v4](https://pkg.go.dev/github.com/shirou/gopsutil/v4@v4.26.6) | v4.26.6 | BSD-3-Clause |
| [github.com/sirupsen/logrus](https://pkg.go.dev/github.com/sirupsen/logrus@v1.9.4) | v1.9.4 | MIT |
| [github.com/skratchdot/open-golang/open](https://pkg.go.dev/github.com/skratchdot/open-golang/open@v0.0.0-20200116055534-eef842397966) | v0.0.0-20200116055534-eef842397966 | MIT |
| [github.com/sony/gobreaker/v2](https://pkg.go.dev/github.com/sony/gobreaker/v2@v2.4.0) | v2.4.0 | MIT |
| [github.com/spacemonkeygo/monkit/v3](https://pkg.go.dev/github.com/spacemonkeygo/monkit/v3@v3.0.25-0.20251022131615-eb24eb109368) | v3.0.25-0.20251022131615-eb24eb109368 | Apache-2.0 |
| [github.com/spf13/pflag](https://pkg.go.dev/github.com/spf13/pflag@v1.0.10) | v1.0.10 | BSD-3-Clause |
| [github.com/stretchr/testify](https://pkg.go.dev/github.com/stretchr/testify@v1.11.1) | v1.11.1 | MIT |
| [github.com/t3rm1n4l/go-mega](https://pkg.go.dev/github.com/t3rm1n4l/go-mega@v0.0.0-20260717075258-c6acd6a5bd04) | v0.0.0-20260717075258-c6acd6a5bd04, modified | MIT |
| [github.com/tyler-smith/go-bip39](https://pkg.go.dev/github.com/tyler-smith/go-bip39@v1.1.0) | v1.1.0 | MIT |
| [github.com/willscott/go-nfs-client/nfs](https://pkg.go.dev/github.com/willscott/go-nfs-client/nfs@v0.0.0-20251022144359-801f10d98886) | v0.0.0-20251022144359-801f10d98886 | BSD-2-Clause |
| [github.com/wk8/go-ordered-map/v2](https://pkg.go.dev/github.com/wk8/go-ordered-map/v2@v2.1.8) | v2.1.8 | Apache-2.0 |
| [github.com/xanzy/ssh-agent](https://pkg.go.dev/github.com/xanzy/ssh-agent@v0.3.3) | v0.3.3 | Apache-2.0 |
| [github.com/youmark/pkcs8](https://pkg.go.dev/github.com/youmark/pkcs8@v0.0.0-20240726163527-a2c0da244d78) | v0.0.0-20240726163527-a2c0da244d78 | MIT |
| [github.com/yunify/qingstor-sdk-go/v3](https://pkg.go.dev/github.com/yunify/qingstor-sdk-go/v3@v3.2.0) | v3.2.0 | Apache-2.0 |
| [github.com/zeebo/blake3](https://pkg.go.dev/github.com/zeebo/blake3@v0.2.4) | v0.2.4 | CC0-1.0 |
| [github.com/zeebo/errs](https://pkg.go.dev/github.com/zeebo/errs@v1.4.0) | v1.4.0 | MIT |
| [github.com/zeebo/xxh3](https://pkg.go.dev/github.com/zeebo/xxh3@v1.1.0) | v1.1.0 | BSD-2-Clause |
| [go.opentelemetry.io/auto/sdk](https://pkg.go.dev/go.opentelemetry.io/auto/sdk@v1.2.1) | v1.2.1 | Apache-2.0 |
| [go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp](https://pkg.go.dev/go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp@v0.69.0) | v0.69.0 | Apache-2.0 |
| [go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp](https://pkg.go.dev/go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp@v0.69.0) | v0.69.0 | BSD-3-Clause |
| [go.opentelemetry.io/otel](https://pkg.go.dev/go.opentelemetry.io/otel@v1.44.0) | v1.44.0 | Apache-2.0 |
| [go.opentelemetry.io/otel](https://pkg.go.dev/go.opentelemetry.io/otel@v1.44.0) | v1.44.0 | BSD-3-Clause |
| [go.opentelemetry.io/otel/metric](https://pkg.go.dev/go.opentelemetry.io/otel/metric@v1.44.0) | v1.44.0 | Apache-2.0 |
| [go.opentelemetry.io/otel/metric](https://pkg.go.dev/go.opentelemetry.io/otel/metric@v1.44.0) | v1.44.0 | BSD-3-Clause |
| [go.opentelemetry.io/otel/trace](https://pkg.go.dev/go.opentelemetry.io/otel/trace@v1.44.0) | v1.44.0 | Apache-2.0 |
| [go.opentelemetry.io/otel/trace](https://pkg.go.dev/go.opentelemetry.io/otel/trace@v1.44.0) | v1.44.0 | BSD-3-Clause |
| [go.yaml.in/yaml/v2](https://pkg.go.dev/go.yaml.in/yaml/v2@v2.4.4) | v2.4.4 | Apache-2.0 |
| [golang.org/x/crypto](https://pkg.go.dev/golang.org/x/crypto@v0.57.0) | v0.57.0 | BSD-3-Clause |
| [golang.org/x/exp](https://pkg.go.dev/golang.org/x/exp@v0.0.0-20260709172345-9ea1abe57597) | v0.0.0-20260709172345-9ea1abe57597 | BSD-3-Clause |
| [golang.org/x/image](https://pkg.go.dev/golang.org/x/image@v0.46.0) | v0.46.0 | BSD-3-Clause |
| [golang.org/x/net](https://pkg.go.dev/golang.org/x/net@v0.59.0) | v0.59.0 | BSD-3-Clause |
| [golang.org/x/oauth2](https://pkg.go.dev/golang.org/x/oauth2@v0.36.0) | v0.36.0 | BSD-3-Clause |
| [golang.org/x/sync](https://pkg.go.dev/golang.org/x/sync@v0.23.0) | v0.23.0 | BSD-3-Clause |
| [golang.org/x/sys](https://pkg.go.dev/golang.org/x/sys@v0.48.0) | v0.48.0 | BSD-3-Clause |
| [golang.org/x/term](https://pkg.go.dev/golang.org/x/term@v0.46.0) | v0.46.0 | BSD-3-Clause |
| [golang.org/x/text](https://pkg.go.dev/golang.org/x/text@v0.42.0) | v0.42.0 | BSD-3-Clause |
| [golang.org/x/time/rate](https://pkg.go.dev/golang.org/x/time/rate@v0.15.0) | v0.15.0 | BSD-3-Clause |
| [google.golang.org/api](https://pkg.go.dev/google.golang.org/api@v0.279.0) | v0.279.0 | BSD-3-Clause |
| [google.golang.org/api/internal/third_party/uritemplates](https://pkg.go.dev/google.golang.org/api/internal/third_party/uritemplates@v0.279.0) | v0.279.0 | BSD-3-Clause |
| [google.golang.org/genproto/googleapis/rpc](https://pkg.go.dev/google.golang.org/genproto/googleapis/rpc@v0.0.0-20260715232425-e75dac1f907d) | v0.0.0-20260715232425-e75dac1f907d | Apache-2.0 |
| [google.golang.org/grpc](https://pkg.go.dev/google.golang.org/grpc@v1.84.0-dev.0.20260723093437-b6eac429d7b6) | v1.84.0-dev.0.20260723093437-b6eac429d7b6 | Apache-2.0 |
| [google.golang.org/protobuf](https://pkg.go.dev/google.golang.org/protobuf@v1.36.11) | v1.36.11 | BSD-3-Clause |
| [gopkg.in/natefinch/lumberjack.v2](https://pkg.go.dev/gopkg.in/natefinch/lumberjack.v2@v2.2.1) | v2.2.1 | MIT |
| [gopkg.in/validator.v2](https://pkg.go.dev/gopkg.in/validator.v2@v2.0.1) | v2.0.1 | Apache-2.0 |
| [gopkg.in/yaml.v2](https://pkg.go.dev/gopkg.in/yaml.v2@v2.4.0) | v2.4.0 | Apache-2.0 |
| [gopkg.in/yaml.v3](https://pkg.go.dev/gopkg.in/yaml.v3@v3.0.1) | v3.0.1 | MIT |
| [moul.io/http2curl/v2](https://pkg.go.dev/moul.io/http2curl/v2@v2.3.0) | v2.3.0 | Apache-2.0 |
| [sigs.k8s.io/yaml/goyaml.v2](https://pkg.go.dev/sigs.k8s.io/yaml/goyaml.v2@v1.6.0) | v1.6.0 | Apache-2.0 |
| [sigs.k8s.io/yaml/goyaml.v2](https://pkg.go.dev/sigs.k8s.io/yaml/goyaml.v2@v1.6.0) | v1.6.0 | BSD-3-Clause |
| [sigs.k8s.io/yaml/goyaml.v2](https://pkg.go.dev/sigs.k8s.io/yaml/goyaml.v2@v1.6.0) | v1.6.0 | MIT |
| [storj.io/common](https://pkg.go.dev/storj.io/common@v0.0.0-20260629224719-ba1bff0a7846) | v0.0.0-20260629224719-ba1bff0a7846 | MIT |
| [storj.io/common/base58](https://pkg.go.dev/storj.io/common/base58@v0.0.0-20260629224719-ba1bff0a7846) | v0.0.0-20260629224719-ba1bff0a7846 | ISC |
| [storj.io/drpc](https://pkg.go.dev/storj.io/drpc@v1.0.0) | v1.0.0 | MIT |
| [storj.io/eventkit](https://pkg.go.dev/storj.io/eventkit@v0.0.0-20260716074419-6861a92e2aa5) | v0.0.0-20260716074419-6861a92e2aa5 | MIT |
| [storj.io/infectious](https://pkg.go.dev/storj.io/infectious@v0.0.2) | v0.0.2 | BSD-2-Clause |
| [storj.io/infectious](https://pkg.go.dev/storj.io/infectious@v0.0.2) | v0.0.2 | MIT |
| [storj.io/picobuf](https://pkg.go.dev/storj.io/picobuf@v0.0.4) | v0.0.4 | MIT |
| [storj.io/picobuf/internal/protowire](https://pkg.go.dev/storj.io/picobuf/internal/protowire@v0.0.4) | v0.0.4 | BSD-3-Clause |
| [storj.io/uplink](https://pkg.go.dev/storj.io/uplink@v1.14.3) | v1.14.3 | MIT |
