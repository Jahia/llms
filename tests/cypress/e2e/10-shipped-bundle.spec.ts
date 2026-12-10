import {fetchFile} from '../support/llms';

/**
 * What the module ships to a browser. The administration panel is a webpack bundle served from the
 * module; a source map beside it hands anyone who can reach the module the original source.
 */
describe('the administration bundle shipped by the module', () => {
    const BUNDLE = '/modules/llms/javascript/apps/llms.bundle.js';

    it('is served, and carries no source map reference', () => {
        fetchFile(BUNDLE).then(response => {
            expect(response.status, 'the bundle is deployed').to.eq(200);
            expect(String(response.body), 'bundle is not empty').to.have.length.greaterThan(1000);
            expect(String(response.body)).to.not.match(/sourceMappingURL/);
        });
    });

    it('has no source map file beside it', () => {
        // The bundle answering 200 first makes the 404 below mean "no map", not "wrong path".
        fetchFile(BUNDLE).its('status').should('eq', 200);
        fetchFile(`${BUNDLE}.map`).its('status').should('eq', 404);
    });
});
